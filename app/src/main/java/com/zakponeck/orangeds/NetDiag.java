package com.zakponeck.orangeds;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Locale;

// Orange DS v2.11: diagnóstico de red para el multijugador online.
//
// La sala Orange DS ya funciona por Wi-Fi local e internet/VPN con el
// anfitrión como relay (v2.4); lo que faltaba era saber POR QUÉ un
// invitado de internet no entra. Esto pregunta a dos servidores STUN
// públicos (solo al tocar el botón, nada en segundo plano) cuál es la
// IP:puerto pública que ve internet para un socket UDP local:
// - Si ambos STUN ven el mismo puerto, el NAT es amable (mapeo
//   independiente del destino): el relay del anfitrión y el reenvío de
//   puertos UDP 7064/47631 tienen oportunidad real.
// - Si ven puertos distintos, es NAT simétrico: sin VPN (Tailscale) o
//   reenvío manual en el router, el invitado de internet no va a entrar.
// - Si la IP pública cae en 100.64.0.0/10, hay CGNAT del proveedor.
// No es Nintendo WFC ni un servidor central: solo diagnóstico honesto.
final class NetDiag {
    private NetDiag() {}

    private static final String[][] STUN_SERVERS = {
            {"stun.l.google.com", "19302"},
            {"stun.cloudflare.com", "3478"},
            {"stun1.l.google.com", "19302"},
    };

    /** Bloqueante (red): llamar desde un hilo, no desde la UI. */
    static String run() {
        StringBuilder sb = new StringBuilder();
        sb.append("IP local: ").append(localIp()).append('\n');
        String[] mapped = new String[2];
        int found = 0;
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setSoTimeout(3000);
            sb.append("Puerto UDP local de prueba: ")
                    .append(socket.getLocalPort()).append('\n');
            for (String[] server : STUN_SERVERS) {
                if (found >= 2) break;
                String result = stunQuery(socket, server[0],
                        Integer.parseInt(server[1]));
                sb.append("STUN ").append(server[0]).append(": ")
                        .append(result == null ? "sin respuesta" : result)
                        .append('\n');
                if (result != null) mapped[found++] = result;
            }
        } catch (Exception e) {
            sb.append("Error de red: ").append(e.getMessage()).append('\n');
        } finally {
            if (socket != null) socket.close();
        }
        sb.append('\n');
        if (found == 0) {
            sb.append("Sin respuesta STUN: puede que la red bloquee UDP "
                    + "saliente. En ese caso el online por internet no va "
                    + "a funcionar aquí; el mismo Wi-Fi y una VPN tipo "
                    + "Tailscale siguen siendo la ruta.");
        } else {
            String ip = mapped[0].substring(0, mapped[0].lastIndexOf(':'));
            if (isCgnat(ip)) {
                sb.append("Tu IP pública ").append(ip)
                        .append(" está en rango CGNAT (100.64.0.0/10): tu "
                                + "proveedor comparte IP y el reenvío de "
                                + "puertos en tu router NO basta. Usa VPN "
                                + "(Tailscale) para invitados de internet, "
                                + "o que el anfitrión sea el otro teléfono.");
            } else if (found == 2 && !mapped[0].equals(mapped[1])) {
                sb.append("NAT simétrico probable: cada servidor ve un "
                        + "puerto distinto (").append(mapped[0])
                        .append(" vs ").append(mapped[1])
                        .append("). Como anfitrión de internet necesitas "
                                + "reenviar UDP ").append(MultiplayerRoom.GAME_PORT)
                        .append(" y ").append(MultiplayerRoom.CONTROL_PORT)
                        .append(" en el router, o usar VPN (Tailscale). "
                                + "Como invitado sí puedes unirte a un "
                                + "anfitrión alcanzable.");
            } else {
                sb.append("NAT amable: internet te ve como ")
                        .append(mapped[0])
                        .append(" de forma estable. Como anfitrión, reenvía "
                                + "UDP ").append(MultiplayerRoom.GAME_PORT)
                        .append(" y ").append(MultiplayerRoom.CONTROL_PORT)
                        .append(" a este teléfono en el router (o usa VPN) "
                                + "y comparte tu IP pública ").append(ip)
                        .append(" con el invitado.");
            }
        }
        sb.append("\n\nEsto no revive Nintendo WFC: la sala sigue siendo "
                + "entre teléfonos Orange DS, con el anfitrión de relay.");
        return sb.toString();
    }

    private static boolean isCgnat(String ip) {
        String[] p = ip.split("\\.");
        if (p.length != 4) return false;
        try {
            int a = Integer.parseInt(p[0]);
            int b = Integer.parseInt(p[1]);
            return a == 100 && b >= 64 && b <= 127;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(
                    NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress addr : Collections.list(
                        ni.getInetAddresses())) {
                    String host = addr.getHostAddress();
                    if (host != null && host.indexOf(':') < 0
                            && !host.startsWith("127."))
                        return host + " (" + ni.getDisplayName() + ")";
                }
            }
        } catch (Exception ignored) {
        }
        return "desconocida";
    }

    // STUN Binding (RFC 5389): petición de 20 bytes, respuesta con
    // XOR-MAPPED-ADDRESS (0x0020) o MAPPED-ADDRESS (0x0001).
    private static String stunQuery(DatagramSocket socket, String host,
                                    int port) {
        try {
            byte[] txid = new byte[12];
            new SecureRandom().nextBytes(txid);
            byte[] req = new byte[20];
            req[0] = 0x00; req[1] = 0x01; // Binding Request
            req[2] = 0x00; req[3] = 0x00; // longitud 0
            req[4] = 0x21; req[5] = 0x12; req[6] = (byte) 0xA4; req[7] = 0x42;
            System.arraycopy(txid, 0, req, 8, 12);
            InetAddress addr = InetAddress.getByName(host);
            socket.send(new DatagramPacket(req, req.length, addr, port));
            byte[] buf = new byte[512];
            DatagramPacket resp = new DatagramPacket(buf, buf.length);
            socket.receive(resp);
            byte[] d = resp.getData();
            int len = resp.getLength();
            if (len < 20 || d[0] != 0x01 || d[1] != 0x01) return null;
            for (int i = 0; i < 12; i++)
                if (d[8 + i] != txid[i]) return null;
            int msgLen = ((d[2] & 0xFF) << 8) | (d[3] & 0xFF);
            int pos = 20;
            int end = Math.min(len, 20 + msgLen);
            while (pos + 4 <= end) {
                int type = ((d[pos] & 0xFF) << 8) | (d[pos + 1] & 0xFF);
                int attrLen = ((d[pos + 2] & 0xFF) << 8) | (d[pos + 3] & 0xFF);
                int val = pos + 4;
                if ((type == 0x0020 || type == 0x0001)
                        && attrLen >= 8 && val + 8 <= end && d[val + 1] == 0x01) {
                    int mappedPort = ((d[val + 2] & 0xFF) << 8)
                            | (d[val + 3] & 0xFF);
                    int[] ip = new int[4];
                    for (int i = 0; i < 4; i++) ip[i] = d[val + 4 + i] & 0xFF;
                    if (type == 0x0020) {
                        mappedPort ^= 0x2112;
                        ip[0] ^= 0x21; ip[1] ^= 0x12;
                        ip[2] ^= 0xA4; ip[3] ^= 0x42;
                    }
                    return String.format(Locale.US, "%d.%d.%d.%d:%d",
                            ip[0], ip[1], ip[2], ip[3], mappedPort);
                }
                pos = val + ((attrLen + 3) & ~3);
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }
}
