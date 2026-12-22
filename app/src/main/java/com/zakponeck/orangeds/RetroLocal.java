package com.zakponeck.orangeds;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Orange DS v2.11: RetroAchievements EN JUEGO, local y honesto.
//
// El núcleo libretro no trae rcheevos, así que no hay desbloqueo oficial
// ni envío a retroachievements.org (eso exige rcheevos con login y hash
// del juego; la clave API sola no puede otorgar logros). Lo que sí hace
// esto de verdad: descarga la lista oficial de logros del juego por la
// API (API_GetGameExtended con el ID del juego en RA), evalúa su lógica
// MemAddr contra la MainRAM del DS en vivo (Native.readSystemRam, solo
// lectura) y desbloquea localmente con aviso, puntos y guardado por
// juego. También acepta logros propios escritos a mano en MemAddr.
//
// Subconjunto MemAddr soportado (el resto se marca "no soportado" y no
// se evalúa, nunca se finge): grupos core/alt (S), condiciones AND con
// N:/O: (and/or next), T:/M: como condición normal, hits (.n.), delta
// (d) y prior (p), tamaños 0xH 8b, 0x 16b, 0xW 24b, 0xX 32b, nibbles
// 0xL/0xU, bits 0xM..0xT, valores decimales y hexadecimales h, operadores
// = != < <= > >=, direcciones dentro de MainRAM (0..0x3FFFFF). No va:
// indirectos I:/K:, aritmética A:/B:/C:/D:, PauseIf/ResetIf P:/R:,
// flotantes f, BCD b, invertido ~.
final class RetroLocal {
    private RetroLocal() {}

    static final int RAM_SIZE = 0x400000; // MainRAM que expone el núcleo

    static final class Achievement {
        long id;              // ID RA o negativo para propios
        String title = "";
        String description = "";
        int points;
        String memAddr = "";
        String unsupported;   // null si se puede evaluar
        boolean unlocked;
        long unlockedAt;
        Compiled compiled;    // null si no compiló
    }

    /** Lee un byte de MainRAM; -1 fuera de rango. */
    interface Ram {
        int read(int address);
    }

    // ---- Compilación MemAddr ----

    private static final class Operand {
        boolean isValue;
        long value;
        int address;
        int size;        // bytes 1..4
        int shift;       // bits (nibble/bit)
        long mask;       // tras desplazar
        int kind;        // 0 actual, 1 delta, 2 prior
        long prev;       // último valor visto
        long prior;      // valor antes del último cambio
        boolean seen;

        long eval(Ram ram) {
            if (isValue) return value;
            long v = 0;
            for (int i = size - 1; i >= 0; i--) {
                int b = ram.read(address + i);
                if (b < 0) b = 0;
                v = (v << 8) | (b & 0xFF);
            }
            v = (v >> shift) & mask;
            long out = kind == 1 ? (seen ? prev : v)
                    : kind == 2 ? (seen ? prior : v) : v;
            if (!seen) { prev = v; prior = v; seen = true; }
            else if (v != prev) { prior = prev; prev = v; }
            return out;
        }

        void resetState() { seen = false; prev = 0; prior = 0; }
    }

    private static final class Condition {
        Operand left, right;
        String op;
        int hitsNeeded = 1;
        int hits;
        boolean orNext;    // O: esta condición OR la siguiente
        boolean andNext;   // N: explícito (AND es el defecto)

        boolean test(Ram ram) {
            long a = left.eval(ram);
            long b = right.eval(ram);
            boolean ok;
            switch (op) {
                case "=": ok = a == b; break;
                case "!=": ok = a != b; break;
                case "<": ok = a < b; break;
                case "<=": ok = a <= b; break;
                case ">": ok = a > b; break;
                case ">=": ok = a >= b; break;
                default: ok = false;
            }
            if (ok && hits < hitsNeeded) hits++;
            return hits >= hitsNeeded;
        }

        void resetState() {
            hits = 0;
            left.resetState();
            right.resetState();
        }
    }

    static final class Compiled {
        // Grupo 0 = core; el resto = alt. Desbloquea si core Y algún alt
        // (o solo core si no hay alt), como en RA.
        final List<List<Condition>> groups = new ArrayList<>();

        boolean evaluate(Ram ram) {
            // Todos los grupos se evalúan siempre: delta/prior/hits de un
            // alt necesitan ver cada muestra aunque el core falle.
            boolean core = evalGroup(groups.get(0), ram);
            if (groups.size() == 1) return core;
            boolean anyAlt = false;
            for (int g = 1; g < groups.size(); g++)
                anyAlt |= evalGroup(groups.get(g), ram);
            return core && anyAlt;
        }

        private boolean evalGroup(List<Condition> conds, Ram ram) {
            // Todas se evalúan siempre (delta/prior/hits necesitan ver
            // cada muestra), luego se combinan AND con O: como OR.
            boolean result = true;
            boolean pendingOr = false;
            boolean first = true;
            for (Condition c : conds) {
                boolean v = c.test(ram);
                if (first) { result = v; first = false; }
                else if (pendingOr) result = result || v;
                else result = result && v;
                pendingOr = c.orNext;
            }
            return result;
        }

        void resetState() {
            for (List<Condition> g : groups)
                for (Condition c : g) c.resetState();
        }
    }

    /** Compila o devuelve el motivo de no soportado en error[0]. */
    static Compiled compile(String memAddr, String[] error) {
        try {
            if (memAddr == null || memAddr.trim().isEmpty())
                throw new IllegalArgumentException("sin lógica MemAddr");
            Compiled out = new Compiled();
            String[] groupStrs = memAddr.trim().split("(?<!0x)S");
            for (String gs : groupStrs) {
                if (gs.isEmpty()) continue;
                List<Condition> group = new ArrayList<>();
                for (String cs : gs.split("_")) {
                    if (cs.isEmpty()) continue;
                    group.add(parseCondition(cs));
                }
                if (group.isEmpty())
                    throw new IllegalArgumentException("grupo vacío");
                out.groups.add(group);
            }
            if (out.groups.isEmpty())
                throw new IllegalArgumentException("sin condiciones");
            return out;
        } catch (IllegalArgumentException e) {
            if (error != null && error.length > 0) error[0] = e.getMessage();
            return null;
        }
    }

    private static Condition parseCondition(String s) {
        Condition c = new Condition();
        int i = 0;
        // Banderas de un carácter seguidas de ':'
        while (i + 1 < s.length() && s.charAt(i + 1) == ':') {
            char flag = Character.toUpperCase(s.charAt(i));
            switch (flag) {
                case 'T': case 'M': case 'E': case 'G':
                    break; // trigger/measured: condición normal aquí
                case 'N': c.andNext = true; break;
                case 'O': c.orNext = true; break;
                default:
                    throw new IllegalArgumentException(
                            "bandera " + flag + ": no soportada");
            }
            i += 2;
        }
        int[] pos = {i};
        c.left = parseOperand(s, pos);
        int opStart = pos[0];
        while (pos[0] < s.length()
                && "=!<>".indexOf(s.charAt(pos[0])) >= 0) pos[0]++;
        c.op = s.substring(opStart, pos[0]);
        if (!c.op.equals("=") && !c.op.equals("!=") && !c.op.equals("<")
                && !c.op.equals("<=") && !c.op.equals(">")
                && !c.op.equals(">="))
            throw new IllegalArgumentException("operador no soportado: " + c.op);
        c.right = parseOperand(s, pos);
        if (pos[0] < s.length() && s.charAt(pos[0]) == '.') {
            int end = s.indexOf('.', pos[0] + 1);
            if (end < 0)
                throw new IllegalArgumentException("hits mal formados");
            c.hitsNeeded = Integer.parseInt(
                    s.substring(pos[0] + 1, end));
            if (c.hitsNeeded < 1) c.hitsNeeded = 1;
            pos[0] = end + 1;
        }
        if (pos[0] != s.length())
            throw new IllegalArgumentException(
                    "no se entiende: " + s.substring(pos[0]));
        return c;
    }

    private static Operand parseOperand(String s, int[] pos) {
        Operand o = new Operand();
        int i = pos[0];
        if (i >= s.length())
            throw new IllegalArgumentException("operando vacío");
        char ch = s.charAt(i);
        if (ch == 'd' || ch == 'p') {
            o.kind = ch == 'd' ? 1 : 2;
            i++;
            if (i >= s.length())
                throw new IllegalArgumentException("delta/prior sin dirección");
            ch = s.charAt(i);
        }
        if (ch == '0' && i + 1 < s.length()
                && (s.charAt(i + 1) == 'x' || s.charAt(i + 1) == 'X')) {
            i += 2;
            o.size = 2; o.shift = 0; o.mask = 0xFFFF; // 0x = 16 bits
            if (i < s.length() && !isHex(s.charAt(i))) {
                char sz = s.charAt(i);
                i++;
                switch (sz) {
                    case 'H': o.size = 1; o.mask = 0xFF; break;
                    case 'W': o.size = 3; o.mask = 0xFFFFFF; break;
                    case 'X': o.size = 4; o.mask = 0xFFFFFFFFL; break;
                    case 'L': o.size = 1; o.shift = 0; o.mask = 0xF; break;
                    case 'U': o.size = 1; o.shift = 4; o.mask = 0xF; break;
                    default:
                        if (sz >= 'M' && sz <= 'T') {
                            o.size = 1; o.shift = sz - 'M'; o.mask = 1;
                        } else {
                            throw new IllegalArgumentException(
                                    "tamaño 0x" + sz + " no soportado");
                        }
                }
            }
            int start = i;
            while (i < s.length() && isHex(s.charAt(i))) i++;
            if (i == start)
                throw new IllegalArgumentException("dirección vacía");
            o.address = (int) Long.parseLong(s.substring(start, i), 16);
            if (o.address < 0 || o.address + o.size > RAM_SIZE)
                throw new IllegalArgumentException(String.format(Locale.US,
                        "dirección 0x%X fuera de MainRAM (4 MB)", o.address));
            pos[0] = i;
            return o;
        }
        if (o.kind != 0)
            throw new IllegalArgumentException("delta/prior solo en memoria");
        if (ch == 'h' || ch == 'H') {
            i++;
            int start = i;
            while (i < s.length() && isHex(s.charAt(i))) i++;
            if (i == start)
                throw new IllegalArgumentException("valor hex vacío");
            o.isValue = true;
            o.value = Long.parseLong(s.substring(start, i), 16);
            pos[0] = i;
            return o;
        }
        if (ch == 'v') { i++; ch = i < s.length() ? s.charAt(i) : 0; }
        if (ch == 'f' || ch == 'b' || ch == '~')
            throw new IllegalArgumentException(
                    "operando '" + ch + "' no soportado");
        int start = i;
        if (ch == '-') i++;
        while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
        if (i == start || (i == start + 1 && s.charAt(start) == '-'))
            throw new IllegalArgumentException(
                    "operando no entendido: " + s.substring(start));
        o.isValue = true;
        o.value = Long.parseLong(s.substring(start, i));
        pos[0] = i;
        return o;
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                || (c >= 'A' && c <= 'F');
    }

    // ---- Serialización simple para SharedPreferences ----
    // Una línea por logro: id \t puntos \t título \t descripción \t
    // MemAddr \t desbloqueado(0/1) \t fecha. Sin saltos ni tabuladores
    // dentro de los campos (se limpian al guardar).

    static String serialize(List<Achievement> list) {
        StringBuilder sb = new StringBuilder();
        for (Achievement a : list) {
            sb.append(a.id).append('\t')
                    .append(a.points).append('\t')
                    .append(clean(a.title)).append('\t')
                    .append(clean(a.description)).append('\t')
                    .append(clean(a.memAddr)).append('\t')
                    .append(a.unlocked ? 1 : 0).append('\t')
                    .append(a.unlockedAt).append('\n');
        }
        return sb.toString();
    }

    static List<Achievement> deserialize(String data) {
        List<Achievement> out = new ArrayList<>();
        if (data == null || data.isEmpty()) return out;
        for (String line : data.split("\n")) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t", -1);
            if (f.length < 7) continue;
            Achievement a = new Achievement();
            try {
                a.id = Long.parseLong(f[0]);
                a.points = Integer.parseInt(f[1]);
                a.unlockedAt = Long.parseLong(f[6]);
            } catch (NumberFormatException e) {
                continue;
            }
            a.title = f[2];
            a.description = f[3];
            a.memAddr = f[4];
            a.unlocked = "1".equals(f[5]);
            String[] err = new String[1];
            a.compiled = compile(a.memAddr, err);
            a.unsupported = a.compiled == null ? err[0] : null;
            out.add(a);
        }
        return out;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ')
                .replace('\r', ' ');
    }
}
