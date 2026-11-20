package com.webgdl.mapa.route;

/** Texto en español, icono y clip de voz de cada maniobra. */
public final class Instructions {
    private Instructions() {}

    public static final int I_STRAIGHT = 0, I_LEFT = 1, I_RIGHT = 2, I_SLIGHT_LEFT = 3, I_SLIGHT_RIGHT = 4,
            I_SHARP_LEFT = 5, I_SHARP_RIGHT = 6, I_UTURN = 7, I_MERGE = 8, I_RAMP_LEFT = 9, I_RAMP_RIGHT = 10,
            I_FORK_LEFT = 11, I_FORK_RIGHT = 12, I_ROUNDABOUT = 13, I_ARRIVE = 14, I_DEPART = 15;

    private static final String[] ORD = {"", "primera", "segunda", "tercera", "cuarta", "quinta", "sexta", "séptima", "octava"};
    private static final String[] CARD = {"norte", "noreste", "este", "sureste", "sur", "suroeste", "oeste", "noroeste"};

    private static boolean left(String m) { return m.contains("left"); }
    private static boolean right(String m) { return m.contains("right"); }
    private static String side(String m) { return left(m) ? " a la izquierda" : right(m) ? " a la derecha" : ""; }
    private static boolean roundabout(String t) { return t.equals("roundabout") || t.equals("rotary"); }

    public static String text(Route.Step s) {
        String t = s.type, m = s.modifier, n = s.name;
        String en = n.isEmpty() ? "" : " en " + n;
        String por = n.isEmpty() ? "" : " por " + n;
        String hacia = n.isEmpty() ? "" : " hacia " + n;
        if (t.equals("depart")) return "Sal hacia el " + CARD[(int) Math.round(((s.bearingAfter % 360) + 360) % 360 / 45.0) % 8] + por;
        if (t.equals("arrive")) return left(m) ? "Tu destino está a la izquierda" : right(m) ? "Tu destino está a la derecha" : "Has llegado a tu destino";
        if (roundabout(t)) {
            if (s.exit >= 1 && s.exit < ORD.length) return "En la glorieta, toma la " + ORD[s.exit] + " salida" + hacia;
            return "Entra a la glorieta" + (n.isEmpty() ? "" : " y sal hacia " + n);
        }
        if (t.equals("exit roundabout") || t.equals("exit rotary")) return "Sal de la glorieta" + hacia;
        if (t.equals("merge")) return "Incorpórate" + (left(m) ? " por la izquierda" : right(m) ? " por la derecha" : "") + (n.isEmpty() ? "" : " a " + n);
        if (t.equals("on ramp")) return "Toma la rampa" + side(m) + hacia;
        if (t.equals("off ramp")) return "Toma la salida" + side(m) + hacia;
        if (t.equals("fork")) return (left(m) ? "Mantente a la izquierda" : right(m) ? "Mantente a la derecha" : "Continúa derecho") + hacia;
        String pre = t.equals("end of road") ? "Al final de la calle, " : t.equals("roundabout turn") ? "En la glorieta, " : "";
        String act;
        if (m.equals("uturn")) act = "da vuelta en U";
        else if (m.equals("sharp left")) act = "da vuelta cerrada a la izquierda";
        else if (m.equals("sharp right")) act = "da vuelta cerrada a la derecha";
        else if (m.equals("slight left")) act = "gira ligeramente a la izquierda";
        else if (m.equals("slight right")) act = "gira ligeramente a la derecha";
        else if (m.equals("left")) act = "gira a la izquierda";
        else if (m.equals("right")) act = "gira a la derecha";
        else return cap(pre + "continúa" + (n.isEmpty() ? " derecho" : por));
        return cap(pre + act + en);
    }
    private static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    public static int icon(Route.Step s) {
        String t = s.type, m = s.modifier;
        if (t.equals("depart")) return I_DEPART;
        if (t.equals("arrive")) return I_ARRIVE;
        if (roundabout(t)) return I_ROUNDABOUT;
        if (t.equals("merge")) return I_MERGE;
        if (t.equals("on ramp") || t.equals("off ramp")) return left(m) ? I_RAMP_LEFT : right(m) ? I_RAMP_RIGHT : I_STRAIGHT;
        if (t.equals("fork")) return left(m) ? I_FORK_LEFT : right(m) ? I_FORK_RIGHT : I_STRAIGHT;
        if (m.equals("uturn")) return I_UTURN;
        if (m.equals("sharp left")) return I_SHARP_LEFT;
        if (m.equals("sharp right")) return I_SHARP_RIGHT;
        if (m.equals("slight left")) return I_SLIGHT_LEFT;
        if (m.equals("slight right")) return I_SLIGHT_RIGHT;
        if (m.equals("left")) return I_LEFT;
        if (m.equals("right")) return I_RIGHT;
        return I_STRAIGHT;
    }

    /** Clip de voz de la maniobra, o null si no se anuncia (cambios de nombre, salidas de glorieta…). */
    public static String clip(Route.Step s) {
        String t = s.type, m = s.modifier;
        if (t.equals("depart") || t.equals("exit roundabout") || t.equals("exit rotary")
                || t.equals("use lane") || t.equals("notification")) return null;
        if (t.equals("arrive")) return "llegada";
        if (roundabout(t)) return s.exit >= 1 && s.exit <= 5 ? "glor" + s.exit : "glor";
        if (t.equals("merge")) return "incorp";
        if (t.equals("on ramp")) return "rampa";
        if (t.equals("off ramp")) return left(m) ? "salida_izq" : right(m) ? "salida_der" : "salida";
        if (t.equals("fork")) return left(m) ? "mant_izq" : right(m) ? "mant_der" : null;
        if (m.equals("uturn")) return "u";
        if (m.equals("sharp left")) return "cer_izq";
        if (m.equals("sharp right")) return "cer_der";
        if (m.equals("slight left")) return "lig_izq";
        if (m.equals("slight right")) return "lig_der";
        if (m.equals("left")) return "izq";
        if (m.equals("right")) return "der";
        return null; // seguir derecho o cambio de nombre: sin aviso
    }
}
