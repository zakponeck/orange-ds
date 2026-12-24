package com.zakponeck.orangeds;

import android.util.Base64;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

// Sala multijugador Orange DS (v2.4; v2.19: invitación completa,
// reconexión automática con conteo, aviso de juego/versión distinta,
// jugadores con tiempo sin señal y pegado de invitación).
//
// Canal de control UDP 47631: descubrimiento en el mismo Wi-Fi sin
// escribir IP, contraseña por hash, lista de jugadores, ping y errores
// visibles. Los paquetes del juego van por NiFi UDP 7064 en el núcleo:
// en LAN por broadcast filtrado por sala; en internet/VPN el invitado
// manda unicast al anfitrión y el anfitrión actúa de relay gratis entre
// invitados y LAN. No hay servidor central ni Nintendo WFC.
public final class MultiplayerRoom {
    public enum Role { OFF, HOST_LAN, GUEST_LAN, HOST_NET, GUEST_NET,
            SPECTATOR_LAN, SPECTATOR_NET }

    public interface Listener { void onStatus(); }

    public static final int CONTROL_PORT = 47631;
    public static final int GAME_PORT = 7064;

    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private static final class Player {
        String id, name, ip;
        int port;
        long lastSeenMs;
        long rttMs = -1;
        boolean host;
        boolean spectator;
    }

    private final String gameName;
    private final String ownId = UUID.randomUUID().toString().substring(0, 8);
    private final Map<String, Player> players = new LinkedHashMap<>();
    private Listener listener;

    private volatile Role role = Role.OFF;
    private volatile boolean running = false;
    private volatile String code = "";
    private volatile String passHash = "";
    private volatile String playerName = "Brandon";
    private volatile String peerHost = "";
    private volatile InetAddress peerAddr;
    private volatile String state = "Sin sala";
    private volatile String lastError = "";
    private volatile String publicIp = "";
    private volatile long startedMs = 0;
    private volatile long lastHostSeenMs = 0;
    private volatile long hostRttMs = -1;
    private volatile String password = "";
    private volatile String peerGame = "";
    private volatile String peerVersion = "";
    private volatile int reconnects = 0;
    private volatile boolean wasConnected = false;
    public static volatile String appVersion = "";
    private DatagramSocket socket;
    private Thread thread;
    private long seq = 0;

    public MultiplayerRoom(String gameName) {
        this.gameName = gameName == null ? "" : gameName;
    }

    public void setListener(Listener l) { listener = l; }
    public boolean isActive() { return running && role != Role.OFF; }
    public Role role() { return role; }
    public String code() { return code; }

    public static String generateCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder("ODS-");
        for (int i = 0; i < 6; i++)
            b.append(CODE_ALPHABET.charAt(r.nextInt(CODE_ALPHABET.length())));
        return b.toString();
    }

    public static String normalizeCode(String raw) {
        if (raw == null) return "";
        String c = raw.trim().toUpperCase(Locale.US).replace(" ", "");
        if (!c.startsWith("ODS-") && c.length() == 6) c = "ODS-" + c;
        return c;
    }

    public static boolean validCode(String c) {
        return c != null && c.matches("ODS-[A-Z0-9]{6}");
    }

    private static String sha256Hex(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(Locale.US, "%02x", x));
            return b.toString();
        } catch (Exception e) {
            return "0000000000000000";
        }
    }

    public static String roomHashHex(String code) {
        return sha256Hex("orange-ds-room|" + normalizeCode(code)).substring(0, 8);
    }

    public static String passHashHex(String code, String password) {
        return sha256Hex("orange-ds-pass|" + normalizeCode(code) + "|"
                + (password == null ? "" : password)).substring(0, 8);
    }

    private String fullPassHash(String code, String password) {
        return sha256Hex("orange-ds-pass|" + normalizeCode(code) + "|"
                + (password == null ? "" : password)).substring(0, 16);
    }

    // Devuelve null si arrancó o el error visible para Brandon.
    public synchronized String start(Role newRole, String rawCode, String password,
                                     String peer, String name) {
        stopInternal(false);
        String c = normalizeCode(rawCode);
        if (!validCode(c)) return "Código inválido: usa ODS-XXXXXX (6 letras/números).";
        role = newRole;
        code = c;
        passHash = fullPassHash(c, password);
        this.password = password == null ? "" : password;
        peerGame = ""; peerVersion = ""; reconnects = 0; wasConnected = false;
        peerHost = peer == null ? "" : peer.trim();
        playerName = (name == null || name.trim().isEmpty())
                ? "Brandon" : name.trim().substring(0, Math.min(24, name.trim().length()));
        lastError = "";
        publicIp = "";
        hostRttMs = -1;
        lastHostSeenMs = 0;
        startedMs = System.currentTimeMillis();
        synchronized (players) { players.clear(); }
        state = isHost() ? "Creando sala…" : "Buscando sala…";
        running = true;
        thread = new Thread(this::loop, "orange-ds-room");
        thread.setDaemon(true);
        thread.start();
        if (newRole == Role.HOST_NET || newRole == Role.GUEST_NET
                || newRole == Role.SPECTATOR_NET)
            new Thread(this::detectPublicIp, "orange-ds-stun").start();
        notifyStatus();
        return null;
    }

    public synchronized void stop() { stopInternal(true); }

    private void stopInternal(boolean sendLeave) {
        if (running && sendLeave) {
            try { sendControl("LEAVE", broadcastOrPeer(), ""); } catch (Exception ignored) {}
        }
        running = false;
        role = Role.OFF;
        state = "Sin sala";
        if (socket != null) {
            try { socket.close(); } catch (Exception ignored) {}
            socket = null;
        }
        Thread t = thread;
        thread = null;
        if (t != null && t != Thread.currentThread()) {
            try { t.join(700); } catch (InterruptedException ignored) {}
        }
        synchronized (players) { players.clear(); }
        notifyStatus();
    }

    private boolean isHost() { return role == Role.HOST_LAN || role == Role.HOST_NET; }
    private boolean isLan() {
        return role == Role.HOST_LAN || role == Role.GUEST_LAN
                || role == Role.SPECTATOR_LAN;
    }
    public boolean isSpectator() {
        return role == Role.SPECTATOR_LAN || role == Role.SPECTATOR_NET;
    }

    private void notifyStatus() {
        Listener l = listener;
        if (l != null) l.onStatus();
    }

    private void setError(String e) {
        if (!e.equals(lastError)) {
            lastError = e;
            notifyStatus();
        }
    }

    private String enc(String s) {
        return Base64.encodeToString((s == null ? "" : s).getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private String dec(String s) {
        try {
            return new String(Base64.decode(s, Base64.URL_SAFE | Base64.NO_WRAP),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private InetAddress broadcastAddr() {
        try { return InetAddress.getByName("255.255.255.255"); }
        catch (Exception e) { return null; }
    }

    private InetAddress broadcastOrPeer() {
        if (isLan()) return broadcastAddr();
        return peerAddr;
    }

    private void sendControl(String type, InetAddress dst, String extra) {
        DatagramSocket s = socket;
        if (s == null || dst == null || !running) return;
        String msg = "ODS1|" + type + "|" + code + "|" + passHash + "|" + ownId
                + "|" + enc(playerName) + "|" + enc(gameName) + "|" + (++seq)
                + "|" + System.currentTimeMillis() + "|" + enc(extra == null ? "" : extra)
                + "|" + enc(appVersion);
        byte[] data = msg.getBytes(StandardCharsets.UTF_8);
        try {
            s.send(new DatagramPacket(data, data.length, dst, CONTROL_PORT));
        } catch (Exception e) {
            setError("No se pudo enviar por UDP " + CONTROL_PORT + ": " + e.getMessage());
        }
    }

    private String playerListExtra() {
        StringBuilder b = new StringBuilder();
        synchronized (players) {
            for (Player p : players.values()) {
                if (b.length() > 0) b.append(';');
                b.append(p.name).append('@').append(p.ip)
                        .append(':').append(p.rttMs)
                        .append(p.host ? ":H" : p.spectator ? ":S" : "");
            }
        }
        return b.toString();
    }

    private void loop() {
        try {
            DatagramSocket s = new DatagramSocket(null);
            s.setReuseAddress(true);
            s.bind(new java.net.InetSocketAddress(CONTROL_PORT));
            s.setBroadcast(true);
            s.setSoTimeout(400);
            socket = s;
        } catch (Exception e) {
            state = "Error de sala";
            setError("No se pudo abrir UDP " + CONTROL_PORT
                    + " (¿otra sala abierta?): " + e.getMessage());
            running = false;
            notifyStatus();
            return;
        }
        if (!peerHost.isEmpty()) {
            try {
                peerAddr = InetAddress.getByName(peerHost);
            } catch (Exception e) {
                state = "Error de sala";
                setError("IP/host del otro jugador no válido: " + peerHost);
                running = false;
                try { socket.close(); } catch (Exception ignored) {}
                notifyStatus();
                return;
            }
        }
        state = isHost() ? "Sala creada, esperando jugadores" : "Buscando sala " + code + "…";
        notifyStatus();
        byte[] buf = new byte[4096];
        long lastHello = 0, lastPing = 0, lastAnnounce = 0;
        while (running) {
            long now = System.currentTimeMillis();
            try {
                if (!isHost() && now - lastHello >= 2000) {
                    lastHello = now;
                    sendControl("HELLO", broadcastOrPeer(), isSpectator() ? "spectator" : "");
                    if (wasConnected && lastHostSeenMs > 0
                            && now - lastHostSeenMs > 8000
                            && !"Reconectando…".equals(state)) {
                        state = "Reconectando…";
                        reconnects++;
                        setError("Se perdió la señal del anfitrión; "
                                + "reintentando solo cada 2 s (intento "
                                + reconnects + "). No cierres la sala.");
                        notifyStatus();
                    }
                    if (lastHostSeenMs == 0 && now - startedMs > 10000) {
                        state = "Sin respuesta todavía";
                        setError(isLan()
                                ? "No se encontró la sala: revisa código, mismo Wi-Fi y que el anfitrión la haya creado."
                                : "Sin respuesta del anfitrión: revisa IP, VPN activa o reenvío UDP "
                                  + GAME_PORT + " y " + CONTROL_PORT + " en su router.");
                    }
                }
                if (isHost() && isLan() && now - lastAnnounce >= 2000) {
                    lastAnnounce = now;
                    sendControl("ANNOUNCE", broadcastAddr(), playerListExtra());
                }
                if (isHost() && !isLan() && peerAddr != null && now - lastAnnounce >= 2000) {
                    // Intento de apertura NAT: si el invitado también puso
                    // nuestra IP pública, ambos lados se escriben.
                    lastAnnounce = now;
                    sendControl("ANNOUNCE", peerAddr, playerListExtra());
                }
                if (now - lastPing >= 2000) {
                    lastPing = now;
                    if (isHost()) {
                        List<Player> copy;
                        synchronized (players) { copy = new ArrayList<>(players.values()); }
                        for (Player p : copy) {
                            try {
                                sendControl("PING", InetAddress.getByName(p.ip),
                                        String.valueOf(now));
                            } catch (Exception ignored) {}
                        }
                    } else if (peerAddr != null || lastHostSeenMs > 0) {
                        InetAddress dst = peerAddr;
                        if (dst == null) {
                            synchronized (players) {
                                for (Player p : players.values())
                                    if (p.host) dst = InetAddress.getByName(p.ip);
                            }
                        }
                        if (dst != null) sendControl("PING", dst, String.valueOf(now));
                    }
                    prune(now);
                }
            } catch (Exception ignored) {}
            try {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                socket.receive(packet);
                handle(packet);
            } catch (java.net.SocketTimeoutException ignored) {
            } catch (Exception e) {
                if (running) setError("Error de red de la sala: " + e.getMessage());
            }
        }
    }

    private void prune(long now) {
        boolean changed = false;
        synchronized (players) {
            List<String> dead = new ArrayList<>();
            for (Player p : players.values())
                if (now - p.lastSeenMs > 12000) dead.add(p.id);
            for (String id : dead) { players.remove(id); changed = true; }
        }
        if (changed) notifyStatus();
    }

    private void handle(DatagramPacket packet) {
        String msg = new String(packet.getData(), packet.getOffset(),
                packet.getLength(), StandardCharsets.UTF_8);
        String[] f = msg.split("\\|", -1);
        if (f.length < 10 || !"ODS1".equals(f[0])) return;
        String type = f[1], room = f[2], pass = f[3], id = f[4];
        if (ownId.equals(id)) return;
        String name = dec(f[5]);
        String extra = dec(f[9]);
        String theirGame = dec(f[6]);
        if (!theirGame.isEmpty()) peerGame = theirGame;
        if (f.length > 10 && !dec(f[10]).isEmpty()) peerVersion = dec(f[10]);
        InetAddress from = packet.getAddress();
        long now = System.currentTimeMillis();
        if (!code.equals(room)) return;
        if (!passHash.equals(pass)) {
            if (isHost() && "HELLO".equals(type)) {
                // Responder solo "contraseña incorrecta", sin datos.
                String err = "ODS1|ERROR|" + code + "|" + pass + "|" + ownId
                        + "|" + enc(playerName) + "|" + enc(gameName) + "|0|"
                        + now + "|" + enc("wrong-password");
                byte[] data = err.getBytes(StandardCharsets.UTF_8);
                try {
                    socket.send(new DatagramPacket(data, data.length, from, CONTROL_PORT));
                } catch (Exception ignored) {}
            }
            return;
        }
        switch (type) {
            case "HELLO":
                if (isHost()) {
                    upsert(id, name, from, false, now);
                    synchronized (players) {
                        Player p = players.get(id);
                        if (p != null) p.spectator = "spectator".equals(extra);
                    }
                    state = "Sala activa";
                    sendControl("WELCOME", from, playerListExtra());
                    notifyStatus();
                }
                break;
            case "ANNOUNCE":
                if (!isHost()) {
                    upsert(id, name, from, true, now);
                    lastHostSeenMs = now;
                    if (peerAddr == null) peerAddr = from;
                    state = "Sala encontrada, uniéndote…";
                    sendControl("HELLO", from, isSpectator() ? "spectator" : "");
                    applyRemoteList(extra, now);
                    notifyStatus();
                }
                break;
            case "WELCOME":
                if (!isHost()) {
                    upsert(id, name, from, true, now);
                    lastHostSeenMs = now;
                    peerAddr = from;
                    state = "Conectado a la sala";
                    wasConnected = true;
                    lastError = "";
                    applyRemoteList(extra, now);
                    notifyStatus();
                }
                break;
            case "PING":
                upsert(id, name, from, !isHost(), now);
                if (!isHost()) lastHostSeenMs = now;
                sendControl("PONG", from, extra);
                break;
            case "PONG": {
                upsert(id, name, from, !isHost(), now);
                long rtt = -1;
                try { rtt = Math.max(0, now - Long.parseLong(extra.trim())); }
                catch (Exception ignored) {}
                synchronized (players) {
                    Player p = players.get(id);
                    if (p != null && rtt >= 0) p.rttMs = rtt;
                }
                if (!isHost()) {
                    lastHostSeenMs = now;
                    if (rtt >= 0) hostRttMs = rtt;
                    if (!"Conectado a la sala".equals(state)) state = "Conectado a la sala";
                    wasConnected = true;
                    lastError = "";
                }
                notifyStatus();
                break;
            }
            case "ERROR":
                if (!isHost() && "wrong-password".equals(extra)) {
                    state = "Contraseña incorrecta";
                    setError("La sala existe pero la contraseña no coincide.");
                    notifyStatus();
                }
                break;
            case "LEAVE":
                synchronized (players) { players.remove(id); }
                notifyStatus();
                break;
            default:
                break;
        }
    }

    private void upsert(String id, String name, InetAddress from, boolean host, long now) {
        synchronized (players) {
            Player p = players.get(id);
            if (p == null) {
                p = new Player();
                p.id = id;
                players.put(id, p);
            }
            p.name = name == null || name.isEmpty() ? "Jugador" : name;
            p.ip = from.getHostAddress();
            p.port = CONTROL_PORT;
            p.host = host;
            p.lastSeenMs = now;
        }
    }

    private void applyRemoteList(String extra, long now) {
        if (extra == null || extra.isEmpty()) return;
        for (String item : extra.split(";")) {
            String[] a = item.split("@", 2);
            if (a.length != 2) continue;
            String[] b = a[1].split(":");
            if (b.length < 1) continue;
            String key = "remote-" + b[0] + "-" + a[0];
            synchronized (players) {
                boolean knownIp = false;
                for (Player p : players.values())
                    if (b[0].equals(p.ip)) { knownIp = true; break; }
                if (knownIp) continue;
                Player p = new Player();
                p.id = key;
                p.name = a[0];
                p.ip = b[0];
                p.port = CONTROL_PORT;
                p.lastSeenMs = now;
                if (b.length > 1) {
                    try { p.rttMs = Long.parseLong(b[1]); } catch (Exception ignored) {}
                }
                p.host = item.endsWith(":H");
                p.spectator = item.endsWith(":S");
                players.put(key, p);
            }
        }
    }

    private void detectPublicIp() {
        // STUN público solo para mostrar tu IP; no se manda la partida.
        try (DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(3500);
            byte[] req = new byte[20];
            req[0] = 0; req[1] = 1; // Binding Request
            req[4] = 0x21; req[5] = 0x12; req[6] = (byte) 0xA4; req[7] = 0x42;
            new SecureRandom().nextBytes(req);
            req[0] = 0; req[1] = 1; req[2] = 0; req[3] = 0;
            req[4] = 0x21; req[5] = 0x12; req[6] = (byte) 0xA4; req[7] = 0x42;
            InetAddress stun = InetAddress.getByName("stun.l.google.com");
            s.send(new DatagramPacket(req, req.length, stun, 19302));
            byte[] resp = new byte[512];
            DatagramPacket p = new DatagramPacket(resp, resp.length);
            s.receive(p);
            int len = ((resp[2] & 0xFF) << 8) | (resp[3] & 0xFF);
            int off = 20;
            while (off + 4 <= 20 + len && off + 4 <= p.getLength()) {
                int type = ((resp[off] & 0xFF) << 8) | (resp[off + 1] & 0xFF);
                int alen = ((resp[off + 2] & 0xFF) << 8) | (resp[off + 3] & 0xFF);
                if ((type == 0x0020 || type == 0x0001) && alen >= 8) {
                    int family = resp[off + 5] & 0xFF;
                    if (family == 1) {
                        int a = resp[off + 8] & 0xFF, b = resp[off + 9] & 0xFF;
                        int c = resp[off + 10] & 0xFF, d = resp[off + 11] & 0xFF;
                        if (type == 0x0020) {
                            a ^= 0x21; b ^= 0x12; c ^= 0xA4; d ^= 0x42;
                        }
                        publicIp = a + "." + b + "." + c + "." + d;
                        notifyStatus();
                        return;
                    }
                }
                off += 4 + ((alen + 3) & ~3);
            }
        } catch (Exception ignored) {
            publicIp = "";
        }
    }

    public static String localIp() {
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            List<String> candidates = new ArrayList<>();
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    String ip = a.getHostAddress();
                    if (ip != null && ip.matches("\\d+\\.\\d+\\.\\d+\\.\\d+"))
                        candidates.add(ip);
                }
            }
            Collections.sort(candidates);
            for (String ip : candidates)
                if (ip.startsWith("192.168.") || ip.startsWith("10."))
                    return ip;
            return candidates.isEmpty() ? "sin IP local" : candidates.get(0);
        } catch (Exception e) {
            return "sin IP local";
        }
    }

    public boolean hasPassword() { return !password.isEmpty(); }
    public String gameName() { return gameName; }

    /** Invitación lista para WhatsApp: código, IP y cómo entrar. */
    public String inviteText() {
        if (!isActive()) return "";
        StringBuilder b = new StringBuilder();
        b.append("🎮 Orange DS · Multijugador\n");
        b.append("Juego: ").append(gameName.isEmpty() ? "(el mismo en ambos)" : gameName).append("\n");
        b.append("Sala: ").append(code).append("\n");
        if (!password.isEmpty())
            b.append("Contraseña: ").append(password).append("\n");
        if (isLan()) {
            b.append("Modo: mismo Wi-Fi (sin IP)\n");
            b.append("Mi IP local: ").append(localIp()).append("\n");
            b.append("Entra en: abre el mismo juego → 👥 Multijugador → "
                    + "«Unirme en este Wi-Fi con el código».");
        } else {
            b.append("Modo: internet/VPN, yo soy el anfitrión (relay)\n");
            if (!publicIp.isEmpty())
                b.append("Mi IP pública: ").append(publicIp).append("\n");
            b.append("Mi IP local/VPN: ").append(localIp()).append("\n");
            b.append("Entra en: abre el mismo juego → 👥 Multijugador → "
                    + "«Unirme por IP internet/VPN» y pon mi IP VPN "
                    + "(Tailscale) o pública. Sin VPN, mi router debe "
                    + "reenviar UDP " + GAME_PORT + " y " + CONTROL_PORT + ".");
        }
        b.append("\nAmbos con la misma versión de Orange DS. "
                + "No es Nintendo WFC.");
        return b.toString();
    }

    /** Extrae ODS-XXXXXX de un texto pegado (invitación completa). */
    public static String extractCode(String text) {
        if (text == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("ODS-[A-Za-z0-9]{6}").matcher(text);
        return m.find() ? normalizeCode(m.group()) : "";
    }

    /** Extrae la primera IP del anfitrión de una invitación pegada. */
    public static String extractIp(String text) {
        if (text == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:pública|VPN|local)\\s*:\\s*(\\d{1,3}(?:\\.\\d{1,3}){3})")
                .matcher(text);
        if (m.find()) return m.group(1);
        m = java.util.regex.Pattern
                .compile("\\b(\\d{1,3}(?:\\.\\d{1,3}){3})\\b").matcher(text);
        return m.find() ? m.group(1) : "";
    }

    public String statusText() {
        if (!isActive()) return "Sin sala activa.";
        StringBuilder b = new StringBuilder();
        b.append(isHost() ? "👑 Anfitrión"
                        : isSpectator() ? "👁 Espectador (solo estado)"
                        : "🎮 Invitado")
                .append(isLan() ? " · mismo Wi-Fi" : " · internet/VPN")
                .append("\nSala: ").append(code)
                .append("\nEstado: ").append(state);
        if (!isHost() && hostRttMs >= 0)
            b.append("\nPing al anfitrión: ").append(hostRttMs).append(" ms");
        b.append("\nTu IP local: ").append(localIp());
        if (!publicIp.isEmpty())
            b.append("\nTu IP pública: ").append(publicIp);
        if (!peerHost.isEmpty())
            b.append("\nOtro jugador / anfitrión: ").append(peerHost);
        b.append("\nJugadores (").append(1 + playerCount()).append("):\n• ")
                .append(playerName).append(" (tú")
                .append(isHost() ? ", anfitrión"
                        : isSpectator() ? ", espectador" : "").append(")");
        synchronized (players) {
            for (Player p : players.values()) {
                b.append("\n• ").append(p.name)
                        .append(p.host ? " (anfitrión)"
                                : p.spectator ? " (espectador)" : "")
                        .append(" · ").append(p.ip);
                if (p.rttMs >= 0) b.append(" · ").append(p.rttMs).append(" ms");
                long silent = (System.currentTimeMillis() - p.lastSeenMs) / 1000;
                if (silent >= 5) b.append(" · sin señal ").append(silent).append(" s");
            }
        }
        long nowMs = System.currentTimeMillis();
        if (!isHost() && lastHostSeenMs > 0)
            b.append("\nSeñal del anfitrión: hace ")
                    .append(Math.max(0, (nowMs - lastHostSeenMs) / 1000))
                    .append(" s");
        if (reconnects > 0)
            b.append("\nReconexiones: ").append(reconnects);
        if (!peerGame.isEmpty() && !gameName.isEmpty()
                && !peerGame.equalsIgnoreCase(gameName))
            b.append("\n⚠ El otro jugador abrió «").append(peerGame)
                    .append("» y tú «").append(gameName)
                    .append("»: deben abrir el mismo juego.");
        if (!peerVersion.isEmpty() && !appVersion.isEmpty()
                && !peerVersion.equals(appVersion))
            b.append("\n⚠ Versiones distintas: tú v").append(appVersion)
                    .append(", el otro v").append(peerVersion)
                    .append(". Actualicen a la misma.");
        if (!lastError.isEmpty())
            b.append("\n⚠ ").append(lastError);
        if (isHost() && !isLan())
            b.append("\nInternet: comparte sala + tu IP pública/VPN. Sin VPN, "
                    + "tu router debe reenviar UDP ").append(GAME_PORT)
                    .append(" y ").append(CONTROL_PORT)
                    .append(" a este teléfono. Con Tailscale/VPN usa tu IP VPN "
                            + "y no hace falta reenviar.");
        return b.toString();
    }

    private int playerCount() {
        synchronized (players) { return players.size(); }
    }
}
