package com.webgdl.mapa.offline;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Catálogo de mapas de Mapsforge: lee el índice de carpetas del servidor (formato de Apache).
 * Java puro, sin Android.
 */
public final class MapCatalog {
    private MapCatalog() {}

    /** Índice de carpetas (pequeño); los mapas se bajan del espejo, que es el recomendado para descargas. */
    public static final String INDEX = "https://download.mapsforge.org/maps/v5/";
    public static final String MIRROR = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/";

    public static final class Entry {
        public final String name, path;   // path relativo a INDEX, p. ej. «north-america/mexico.map»
        public final boolean folder;
        public final long bytes;           // aproximado (el índice redondea), -1 si no se sabe
        public final String date;          // «2026-06-28» o ""
        Entry(String name, String path, boolean folder, long bytes, String date) {
            this.name = name; this.path = path; this.folder = folder; this.bytes = bytes; this.date = date;
        }
        public String label() { return pretty(name); }
    }

    private static final Pattern LINK = Pattern.compile("<a\\s+href=\"([^\"]+)\"[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})(?:\\s+\\d{1,2}:\\d{2})?");
    private static final Pattern SIZE = Pattern.compile("(?:^|\\s)(\\d+(?:\\.\\d+)?)([KMGT]?)(?=\\s|$)");

    /** Lee un índice de Apache (tabla o texto preformateado). base = ruta de esta carpeta, p. ej. «north-america/». */
    public static List<Entry> parse(String html, String base) {
        List<Entry> out = new ArrayList<>();
        Matcher m = LINK.matcher(html);
        List<int[]> pos = new ArrayList<>();
        List<String> hrefs = new ArrayList<>();
        while (m.find()) { pos.add(new int[]{m.start(), m.end()}); hrefs.add(m.group(1)); }
        for (int i = 0; i < hrefs.size(); i++) {
            String href = hrefs.get(i);
            if (href.startsWith("?") || href.startsWith("/") || href.startsWith("..") || href.contains("://")
                    || href.startsWith("#") || href.startsWith("mailto:")) continue;
            boolean folder = href.endsWith("/");
            String name = decode(folder ? href.substring(0, href.length() - 1) : href);
            if (name.isEmpty() || name.contains("/")) continue;
            if (!folder && !name.toLowerCase(Locale.ROOT).endsWith(".map")) continue;
            int from = pos.get(i)[1], to = i + 1 < pos.size() ? pos.get(i + 1)[0] : html.length();
            String tail = html.substring(from, Math.min(to, from + 600));
            int close = tail.indexOf("</a>");
            if (close >= 0) tail = tail.substring(close + 4);
            tail = tail.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ");
            int nl = tail.indexOf('\n');
            String line = tail;
            // en el formato preformateado, cada entrada ocupa su línea
            if (nl >= 0 && !html.contains("<td")) line = tail.substring(0, nl);
            String date = "";
            Matcher dm = DATE.matcher(line);
            if (dm.find()) { date = dm.group(1); line = line.substring(dm.end()); }
            long bytes = -1;
            Matcher sm = SIZE.matcher(" " + line.trim() + " ");
            if (!folder && sm.find()) bytes = bytes(sm.group(1), sm.group(2));
            out.add(new Entry(name, base + (folder ? name + "/" : name), folder, bytes, date));
        }
        // carpetas primero, luego mapas, en orden alfabético
        java.util.Collections.sort(out, new java.util.Comparator<Entry>() {
            public int compare(Entry a, Entry b) {
                if (a.folder != b.folder) return a.folder ? -1 : 1;
                return a.label().compareToIgnoreCase(b.label());
            }
        });
        return out;
    }

    static long bytes(String num, String unit) {
        double v = Double.parseDouble(num);
        int k = "KMGT".indexOf(unit.isEmpty() ? ' ' : unit.charAt(0)) + 1;   // "" → 0
        return (long) (v * Math.pow(1024, k));
    }

    private static String decode(String s) {
        try { return java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8"); } catch (Exception e) { return s; }
    }

    private static final String[][] NAMES = {
            {"north-america", "Norteamérica"}, {"south-america", "Sudamérica"}, {"central-america", "Centroamérica"},
            {"europe", "Europa"}, {"asia", "Asia"}, {"africa", "África"}, {"australia-oceania", "Australia y Oceanía"},
            {"antarctica", "Antártida"}, {"russia", "Rusia"}, {"world", "Mundo"},
            {"mexico", "México"}, {"us", "Estados Unidos"}, {"canada", "Canadá"}, {"greenland", "Groenlandia"},
            {"us-midwest", "EE. UU. (Medio Oeste)"}, {"us-northeast", "EE. UU. (Noreste)"}, {"us-south", "EE. UU. (Sur)"},
            {"us-west", "EE. UU. (Oeste)"}, {"guatemala", "Guatemala"}, {"belize", "Belice"}, {"el-salvador", "El Salvador"},
            {"honduras", "Honduras"}, {"nicaragua", "Nicaragua"}, {"costa-rica", "Costa Rica"}, {"panama", "Panamá"},
            {"spain", "España"}, {"colombia", "Colombia"}, {"peru", "Perú"}, {"chile", "Chile"}, {"argentina", "Argentina"},
            {"venezuela", "Venezuela"}, {"ecuador", "Ecuador"}, {"bolivia", "Bolivia"}, {"paraguay", "Paraguay"},
            {"uruguay", "Uruguay"}, {"brazil", "Brasil"}, {"cuba", "Cuba"}, {"dominican-republic", "República Dominicana"},
            {"haiti-and-domrep", "Haití y Rep. Dominicana"},
    };
    /** «north-america/» → «Norteamérica»; «new-mexico.map» → «New Mexico». */
    public static String pretty(String name) {
        String n = name.toLowerCase(Locale.ROOT).endsWith(".map") ? name.substring(0, name.length() - 4) : name;
        for (String[] k : NAMES) if (k[0].equals(n)) return k[1];
        StringBuilder b = new StringBuilder();
        for (String w : n.split("[-_]")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    public static String size(long bytes) {
        if (bytes < 0) return "";
        if (bytes < (1L << 20)) return Math.max(1, bytes >> 10) + " KB";
        if (bytes < (1L << 30)) return (bytes >> 20) + " MB";
        return String.format(Locale.US, "%.1f GB", bytes / (double) (1L << 30));
    }
}
