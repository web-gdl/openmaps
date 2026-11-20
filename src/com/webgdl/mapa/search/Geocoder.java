package com.webgdl.mapa.search;

import com.webgdl.mapa.net.Http;
import com.webgdl.mapa.net.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Búsqueda de lugares: Nominatim (OpenStreetMap) y Photon como respaldo. */
public final class Geocoder {
    private Geocoder() {}
    static final String NOMINATIM = "https://nominatim.openstreetmap.org/";
    static final String PHOTON = "https://photon.komoot.io/";

    private static final Pattern COORDS = Pattern.compile("^\\s*(-?\\d{1,2}(?:\\.\\d+)?)\\s*[,; ]\\s*(-?\\d{1,3}(?:\\.\\d+)?)\\s*$");

    /** «20.67, -103.35» → lugar directo, sin red. */
    public static Place parseCoords(String q) {
        Matcher m = COORDS.matcher(q == null ? "" : q);
        if (!m.matches()) return null;
        double la = Double.parseDouble(m.group(1)), lo = Double.parseDouble(m.group(2));
        if (Math.abs(la) > 85 || Math.abs(lo) > 180) return null;
        return new Place(String.format(Locale.US, "%.5f, %.5f", la, lo), "Coordenadas", la, lo);
    }

    /** Interpreta enlaces geo: y google.navigation: de otras apps. Devuelve lugar o, en detail «?», texto a buscar. */
    public static Place parseUri(String uri) {
        if (uri == null) return null;
        String u = uri;
        try { u = java.net.URLDecoder.decode(uri.replace("+", "%20"), "UTF-8"); } catch (Exception ignored) { }
        String q = null;
        Matcher mq = Pattern.compile("[?&]q=([^&]*)").matcher(u);
        if (mq.find()) q = mq.group(1).trim();
        if (u.startsWith("google.navigation:") && q == null) {
            Matcher m2 = Pattern.compile("q=([^&]*)").matcher(u);
            if (m2.find()) q = m2.group(1).trim();
        }
        if (q != null && !q.isEmpty()) {
            Matcher lbl = Pattern.compile("^(-?\\d+(?:\\.\\d+)?),(-?\\d+(?:\\.\\d+)?)\\s*(?:\\((.*)\\))?$").matcher(q);
            if (lbl.matches()) {
                Place c = parseCoords(lbl.group(1) + "," + lbl.group(2));
                if (c != null) return lbl.group(3) != null && !lbl.group(3).isEmpty() ? new Place(lbl.group(3), "", c.lat, c.lon) : c;
            }
            return new Place(q, "?", 0, 0);
        }
        if (u.startsWith("geo:")) {
            String body = u.substring(4);
            int cut = body.indexOf('?'); if (cut >= 0) body = body.substring(0, cut);
            cut = body.indexOf(';'); if (cut >= 0) body = body.substring(0, cut);
            Place c = parseCoords(body);
            if (c != null && (c.lat != 0 || c.lon != 0)) return c;
        }
        return null;
    }

    /** Sugerencias mientras se escribe (Photon está hecho para eso; Nominatim lo prohíbe). */
    public static List<Place> suggest(String q, double lat, double lon) throws IOException {
        List<Place> l = photon(q, lat, lon, 8);
        return rank(l, new ArrayList<Place>(), new ArrayList<Place>(), lat, lon);
    }
    static String photonUrl(String q, double lat, double lon, int limit, boolean tuned) {
        return PHOTON + "api/?limit=" + limit + "&q=" + Http.enc(q)
                + String.format(Locale.US, "&lat=%.4f&lon=%.4f", lat, lon) + (tuned ? "&zoom=11&location_bias_scale=0.5" : "");
    }
    private static List<Place> photon(String q, double lat, double lon, int limit) throws IOException {
        try { return parsePhoton(Http.getText(photonUrl(q, lat, lon, limit, true), 1 << 20, 8000)); }
        catch (Http.StatusException e) {
            if (e.code != 400) throw e;   // el servidor no acepta el ajuste fino: se pide sin él
            return parsePhoton(Http.getText(photonUrl(q, lat, lon, limit, false), 1 << 20, 8000));
        }
    }
    static String nominatimUrl(String q, double lat, double lon, double box, boolean bounded) {
        return NOMINATIM + "search?format=jsonv2&limit=10&accept-language=es&q=" + Http.enc(q)
                + String.format(Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f", lon - box, lat + box, lon + box, lat - box)
                + (bounded ? "&bounded=1" : "");
    }

    /**
     * Búsqueda completa: primero cerca de (lat, lon), luego Photon y, si hace falta, en todo el mundo.
     * Falla solo si fallan todas las fuentes.
     */
    public static List<Place> search(String q, double lat, double lon) throws IOException {
        IOException err = null;
        int okSources = 0;
        List<Place> near = new ArrayList<>(), ph = new ArrayList<>(), far = new ArrayList<>();
        try { near = parseNominatim(Http.getText(nominatimUrl(q, lat, lon, 0.6, true), 1 << 20, 10000)); okSources++; }
        catch (IOException e) { err = e; }
        try { ph = photon(q, lat, lon, 10); okSources++; }
        catch (IOException e) { if (err == null) err = e; }
        if (near.size() < 4) {
            try {
                if (okSources > 0) Thread.sleep(1000);   // Nominatim: máximo una petición por segundo
                far = parseNominatim(Http.getText(nominatimUrl(q, lat, lon, 2.0, false), 1 << 20, 10000)); okSources++;
            } catch (IOException e) { if (err == null) err = e; }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        if (okSources == 0) throw err;
        return rank(near, ph, far, lat, lon);
    }

    /** Une las fuentes sin duplicados: lo cercano primero, lo lejano después. */
    public static List<Place> rank(List<Place> near, List<Place> photon, List<Place> far, double lat, double lon) {
        final List<Place> out = new ArrayList<>();
        final List<Double> score = new ArrayList<>();
        List<List<Place>> src = new ArrayList<>();
        src.add(near); src.add(photon); src.add(far);
        double[] tier = {0, 2, 5};
        for (int t = 0; t < 3; t++) {
            int pos = 0;
            for (Place p : src.get(t)) {
                boolean dup = false;
                for (Place o : out) {
                    double d = com.webgdl.mapa.geo.Geo.dist(p.lat, p.lon, o.lat, o.lon);
                    if (d < 30 || (d < 400 && fold(p.name).equals(fold(o.name)))) { dup = true; break; }
                }
                if (dup) continue;
                double km = com.webgdl.mapa.geo.Geo.dist(lat, lon, p.lat, p.lon) / 1000.0;
                // la posición que dio el servidor manda; la distancia desempata y hunde lo muy lejano
                double s = tier[t] + pos * 0.6 + Math.min(8, Math.log10(1 + km) * 2.2);
                int i = 0;
                while (i < out.size() && score.get(i) <= s) i++;
                out.add(i, p); score.add(i, s);
                pos++;
            }
        }
        while (out.size() > 14) out.remove(out.size() - 1);
        return out;
    }

    /** Minúsculas sin acentos, para comparar textos. */
    public static String fold(String s) {
        String n = java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD);
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.getType(c) != Character.NON_SPACING_MARK) b.append(Character.toLowerCase(c));
        }
        return b.toString().trim();
    }

    private static final String[][] KINDS = {
            {"fuel", "Gasolinera"}, {"restaurant", "Restaurante"}, {"fast_food", "Comida rápida"}, {"cafe", "Café"},
            {"bar", "Bar"}, {"pharmacy", "Farmacia"}, {"hospital", "Hospital"}, {"clinic", "Clínica"}, {"bank", "Banco"},
            {"atm", "Cajero"}, {"school", "Escuela"}, {"university", "Universidad"}, {"parking", "Estacionamiento"},
            {"supermarket", "Supermercado"}, {"convenience", "Tienda"}, {"mall", "Centro comercial"}, {"hotel", "Hotel"},
            {"motel", "Motel"}, {"place_of_worship", "Templo"}, {"police", "Policía"}, {"bus_station", "Central de autobuses"},
            {"aerodrome", "Aeropuerto"}, {"park", "Parque"}, {"stadium", "Estadio"}, {"cinema", "Cine"},
            {"car_repair", "Taller"}, {"car_wash", "Autolavado"}, {"marketplace", "Mercado"}, {"museum", "Museo"},
            {"city", "Ciudad"}, {"town", "Ciudad"}, {"village", "Poblado"}, {"hamlet", "Poblado"}, {"suburb", "Colonia"},
            {"neighbourhood", "Colonia"}, {"quarter", "Colonia"}, {"state", "Estado"}, {"country", "País"},
            {"house", "Domicilio"}, {"residential", "Calle"}, {"tertiary", "Calle"}, {"secondary", "Avenida"},
            {"primary", "Avenida"}, {"trunk", "Carretera"}, {"motorway", "Autopista"}, {"unclassified", "Calle"},
            {"service", "Calle"}, {"living_street", "Calle"}, {"pedestrian", "Calle peatonal"},
    };
    /** Tipo de lugar en español a partir de las etiquetas de OpenStreetMap, o "". */
    static String kind(String key, String value) {
        for (String[] k : KINDS) if (k[0].equals(value)) return k[1];
        if ("shop".equals(key)) return "Tienda";
        if ("highway".equals(key)) return "Calle";
        return "";
    }
    private static String withKind(String kind, String name, String detail) {
        if (kind.isEmpty() || fold(name).startsWith(fold(kind))) return detail;
        return detail.isEmpty() ? kind : kind + " · " + detail;
    }

    public static Place reverse(double lat, double lon) throws IOException {
        String t = Http.getText(NOMINATIM + String.format(Locale.US, "reverse?format=jsonv2&zoom=18&accept-language=es&lat=%.6f&lon=%.6f", lat, lon), 1 << 18, 10000);
        Object o;
        try { o = Json.parse(t); } catch (RuntimeException e) { throw new IOException("respuesta no válida"); }
        Place p = fromNominatim(o, lat, lon);
        return p == null ? null : new Place(p.name, p.detail, lat, lon);
    }

    public static List<Place> parseNominatim(String json) throws IOException {
        Object root;
        try { root = Json.parse(json); } catch (RuntimeException e) { throw new IOException("respuesta no válida"); }
        List<Place> out = new ArrayList<>();
        for (Object o : Json.arr(root)) {
            Place p = fromNominatim(o, Double.NaN, Double.NaN);
            if (p != null) out.add(p);
        }
        return out;
    }
    private static Place fromNominatim(Object o, double dlat, double dlon) {
        double la = Json.dbl(o, "lat", dlat), lo = Json.dbl(o, "lon", dlon);
        String full = Json.str(o, "display_name");
        if (Double.isNaN(la) || Double.isNaN(lo) || full.isEmpty()) return null;
        String[] parts = full.split(",\\s*");
        String name = Json.str(o, "name");
        int skip = 0;
        if (name.isEmpty()) {
            name = parts[0]; skip = 1;
            // «123, Calle X» → «Calle X 123»
            if (parts.length > 1 && parts[0].matches("\\d+[A-Za-z]?")) { name = parts[1] + " " + parts[0]; skip = 2; }
        } else if (parts[0].equals(name)) skip = 1;
        StringBuilder d = new StringBuilder();
        for (int i = skip, c = 0; i < parts.length && c < 4; i++, c++) {
            if (parts[i].matches("\\d{4,6}")) { c--; continue; }   // código postal
            if (d.length() > 0) d.append(", ");
            d.append(parts[i]);
        }
        return new Place(name, withKind(kind(Json.str(o, "category"), Json.str(o, "type")), name, d.toString()), la, lo);
    }

    public static List<Place> parsePhoton(String json) throws IOException {
        Object root;
        try { root = Json.parse(json); } catch (RuntimeException e) { throw new IOException("respuesta no válida"); }
        List<Place> out = new ArrayList<>();
        for (Object f : Json.arr(Json.get(root, "features"))) {
            List<Object> c = Json.arr(Json.get(Json.get(f, "geometry"), "coordinates"));
            if (c.size() < 2 || !(c.get(0) instanceof Double) || !(c.get(1) instanceof Double)) continue;
            Object p = Json.get(f, "properties");
            String street = Json.str(p, "street"), num = Json.str(p, "housenumber");
            String addr = street.isEmpty() ? "" : street + (num.isEmpty() ? "" : " " + num);
            String name = Json.str(p, "name");
            StringBuilder d = new StringBuilder();
            if (name.isEmpty()) name = addr; else if (!addr.isEmpty()) d.append(addr);
            for (String k : new String[]{"district", "city", "state", "country"}) {
                String v = Json.str(p, k);
                if (v.isEmpty() || v.equals(name)) continue;
                if (d.length() > 0) d.append(", ");
                d.append(v);
            }
            if (name.isEmpty()) continue;
            out.add(new Place(name, withKind(kind(Json.str(p, "osm_key"), Json.str(p, "osm_value")), name, d.toString()), (Double) c.get(1), (Double) c.get(0)));
        }
        return out;
    }
}
