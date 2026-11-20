package com.webgdl.mapa.net;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lector JSON mínimo: Map, List, String, Double, Boolean o null. */
public final class Json {
    private final String s; private int p;
    private Json(String s) { this.s = s; }

    public static Object parse(String text) {
        Json j = new Json(text);
        j.ws();
        Object o = j.value(0);
        j.ws();
        if (j.p != j.s.length()) throw j.err("sobra texto");
        return o;
    }
    private IllegalArgumentException err(String m) { return new IllegalArgumentException("JSON: " + m + " en " + p); }
    private void ws() { while (p < s.length() && s.charAt(p) <= ' ') p++; }
    private Object value(int depth) {
        if (depth > 64) throw err("demasiado anidado");
        if (p >= s.length()) throw err("fin inesperado");
        char c = s.charAt(p);
        if (c == '{') {
            p++; Map<String, Object> m = new LinkedHashMap<>();
            ws();
            if (peek() == '}') { p++; return m; }
            while (true) {
                ws();
                if (peek() != '"') throw err("se esperaba clave");
                String k = string();
                ws();
                if (peek() != ':') throw err("se esperaba :");
                p++; ws();
                m.put(k, value(depth + 1));
                ws();
                char d = peek();
                if (d == ',') { p++; continue; }
                if (d == '}') { p++; return m; }
                throw err("se esperaba , o }");
            }
        }
        if (c == '[') {
            p++; List<Object> l = new ArrayList<>();
            ws();
            if (peek() == ']') { p++; return l; }
            while (true) {
                ws();
                l.add(value(depth + 1));
                ws();
                char d = peek();
                if (d == ',') { p++; continue; }
                if (d == ']') { p++; return l; }
                throw err("se esperaba , o ]");
            }
        }
        if (c == '"') return string();
        if (s.startsWith("true", p)) { p += 4; return Boolean.TRUE; }
        if (s.startsWith("false", p)) { p += 5; return Boolean.FALSE; }
        if (s.startsWith("null", p)) { p += 4; return null; }
        int st = p;
        while (p < s.length() && "+-0123456789.eE".indexOf(s.charAt(p)) >= 0) p++;
        if (st == p) throw err("valor no válido");
        try { return Double.valueOf(s.substring(st, p)); } catch (NumberFormatException e) { throw err("número"); }
    }
    private char peek() { if (p >= s.length()) throw err("fin inesperado"); return s.charAt(p); }
    private String string() {
        p++;
        StringBuilder b = new StringBuilder();
        while (true) {
            if (p >= s.length()) throw err("cadena sin cerrar");
            char c = s.charAt(p++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            if (p >= s.length()) throw err("escape");
            char e = s.charAt(p++);
            switch (e) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u':
                    if (p + 4 > s.length()) throw err("unicode");
                    try { b.append((char) Integer.parseInt(s.substring(p, p + 4), 16)); }
                    catch (NumberFormatException x) { throw err("unicode"); }
                    p += 4; break;
                default: b.append(e);
            }
        }
    }

    // Accesos tolerantes
    @SuppressWarnings("unchecked")
    public static Map<String, Object> obj(Object o) { return o instanceof Map ? (Map<String, Object>) o : null; }
    @SuppressWarnings("unchecked")
    public static List<Object> arr(Object o) { return o instanceof List ? (List<Object>) o : new ArrayList<Object>(); }
    public static Object get(Object o, String k) { Map<String, Object> m = obj(o); return m == null ? null : m.get(k); }
    public static String str(Object o, String k) { Object v = get(o, k); return v instanceof String ? (String) v : (v instanceof Double ? num(v) : ""); }
    private static String num(Object v) { double d = (Double) v; return d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf((long) d) : String.valueOf(d); }
    public static double dbl(Object o, String k, double def) {
        Object v = get(o, k);
        if (v instanceof Double) return (Double) v;
        if (v instanceof String) { try { return Double.parseDouble((String) v); } catch (NumberFormatException e) { return def; } }
        return def;
    }
}
