import com.webgdl.mapa.geo.Geo;
import com.webgdl.mapa.net.Json;
import com.webgdl.mapa.route.Instructions;
import com.webgdl.mapa.route.Navigator;
import com.webgdl.mapa.route.Route;
import com.webgdl.mapa.route.Router;
import com.webgdl.mapa.search.Geocoder;
import com.webgdl.mapa.search.Place;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class Tests {
    static int ok, bad;
    static void check(String name, boolean c) { if (c) ok++; else { bad++; System.out.println("FALLA: " + name); } }
    static void near(String name, double a, double b, double tol) { check(name + " (" + a + " vs " + b + ")", Math.abs(a - b) <= tol); }

    static String enc(double[] ll) {   // polilínea precisión 6
        StringBuilder sb = new StringBuilder();
        long pla = 0, plo = 0;
        for (int i = 0; i < ll.length; i += 2) {
            long la = Math.round(ll[i] * 1e6), lo = Math.round(ll[i + 1] * 1e6);
            for (long v : new long[]{la - pla, lo - plo}) {
                v = v < 0 ? ~(v << 1) : v << 1;
                while (v >= 0x20) { sb.append((char) ((0x20 | (v & 0x1f)) + 63)); v >>= 5; }
                sb.append((char) (v + 63));
            }
            pla = la; plo = lo;
        }
        return sb.toString().replace("\\", "\\\\");
    }
    static double[] line(double la1, double lo1, double la2, double lo2, int n) {
        double[] o = new double[(n + 1) * 2];
        for (int i = 0; i <= n; i++) { o[2 * i] = la1 + (la2 - la1) * i / n; o[2 * i + 1] = lo1 + (lo2 - lo1) * i / n; }
        return o;
    }
    static String step(String type, String mod, String name, double dist, double dur, double[] geom, int exit) {
        return String.format(Locale.US, "{\"distance\":%.1f,\"duration\":%.1f,\"name\":\"%s\",\"geometry\":\"%s\",\"maneuver\":{\"type\":\"%s\"%s%s,\"bearing_after\":0,\"location\":[%f,%f]}}",
                dist, dur, name, enc(geom), type, mod == null ? "" : ",\"modifier\":\"" + mod + "\"", exit > 0 ? ",\"exit\":" + exit : "", geom[1], geom[0]);
    }
    // Ruta en L: 1500 m al norte, vuelta a la derecha, 800 m al este.
    static final double LA0 = 20.67, LO0 = -103.35, LA1 = 20.67 + 1500 / 111195.0, LO1 = -103.35 + 800 / (111195.0 * Math.cos(Math.toRadians(20.6835)));
    static String fixture() {
        String s1 = step("depart", null, "Av. Norte", 1500, 120, line(LA0, LO0, LA1, LO0, 15), 0);
        String s2 = step("turn", "right", "Calle Este", 800, 80, line(LA1, LO0, LA1, LO1, 8), 0);
        String s3 = step("arrive", "left", "Calle Este", 0, 0, new double[]{LA1, LO1, LA1, LO1}, 0);
        return "{\"code\":\"Ok\",\"routes\":[{\"distance\":2300.0,\"duration\":200.0,\"legs\":[{\"steps\":[" + s1 + "," + s2 + "," + s3 + "]}]}],\"waypoints\":[]}";
    }

    static void offlineTests() {
        // índice de Apache en forma de tabla (como download.mapsforge.org)
        String table = "<html><body><h1>Index of /maps/v5/north-america</h1><table>"
                + "<tr><th><a href=\"?C=N;O=D\">Name</a></th><th><a href=\"?C=M;O=A\">Last modified</a></th><th><a href=\"?C=S;O=A\">Size</a></th></tr>"
                + "<tr><td><a href=\"/maps/v5/\">Parent Directory</a></td><td>&nbsp;</td><td align=\"right\">  - </td></tr>"
                + "<tr><td><a href=\"canada/\">canada/</a></td><td align=\"right\">2026-11-17 13:35  </td><td align=\"right\">  - </td></tr>"
                + "<tr><td><a href=\"mexico.map\">mexico.map</a></td><td align=\"right\">2026-06-28 11:49  </td><td align=\"right\">686M</td></tr>"
                + "<tr><td><a href=\"us-south.map\">us-south.map</a></td><td align=\"right\">2025-02-17 22:33  </td><td align=\"right\">2.8G</td></tr>"
                + "<tr><td><a href=\"leeme.txt\">leeme.txt</a></td><td align=\"right\">2025-02-17 22:33  </td><td align=\"right\">1.2K</td></tr>"
                + "</table></body></html>";
        List<com.webgdl.mapa.offline.MapCatalog.Entry> e = com.webgdl.mapa.offline.MapCatalog.parse(table, "north-america/");
        check("catálogo: carpeta y dos mapas, sin padre ni txt", e.size() == 3 && e.get(0).folder && e.get(0).path.equals("north-america/canada/"));
        com.webgdl.mapa.offline.MapCatalog.Entry mx = null;
        for (com.webgdl.mapa.offline.MapCatalog.Entry x : e) if (x.name.equals("mexico.map")) mx = x;
        check("catálogo: México", mx != null && mx.label().equals("México") && mx.path.equals("north-america/mexico.map")
                && mx.date.equals("2026-06-28") && mx.bytes == 686L * 1024 * 1024);
        check("catálogo: tamaño en GB", e.get(e.size() - 1).bytes == (long) (2.8 * 1024 * 1024 * 1024) || e.get(1).bytes == (long) (2.8 * 1024 * 1024 * 1024));
        // forma preformateada
        String pre = "<pre><a href=\"../\">../</a>\n<a href=\"belize.map\">belize.map</a>     2026-05-01 10:00   12M\n"
                + "<a href=\"south-america/\">south-america/</a>  2026-05-01 10:00    -\n</pre>";
        e = com.webgdl.mapa.offline.MapCatalog.parse(pre, "");
        check("catálogo: formato pre", e.size() == 2 && e.get(0).label().equals("Sudamérica") && e.get(1).bytes == 12L * 1024 * 1024 && e.get(1).date.equals("2026-05-01"));
        check("catálogo: nombres", com.webgdl.mapa.offline.MapCatalog.pretty("new-mexico.map").equals("New Mexico")
                && com.webgdl.mapa.offline.MapCatalog.pretty("north-america").equals("Norteamérica"));
        check("catálogo: tamaños", com.webgdl.mapa.offline.MapCatalog.size(686L << 20).equals("686 MB")
                && com.webgdl.mapa.offline.MapCatalog.size(3L << 30).equals("3.0 GB") && com.webgdl.mapa.offline.MapCatalog.size(-1).isEmpty());
        // cobertura de teselas: México aproximado
        double a1 = 14.3, o1 = -118.5, a2 = 32.8, o2 = -86.6;
        int z = 12;
        int gx = (int) (Geo.lonToX(-103.35) * (1 << z)), gy = (int) (Geo.latToY(20.67) * (1 << z));
        check("tesela dentro (Guadalajara)", Geo.tileIntersects(z, gx, gy, a1, o1, a2, o2));
        int mx2 = (int) (Geo.lonToX(-3.7) * (1 << z)), my2 = (int) (Geo.latToY(40.4) * (1 << z));
        check("tesela fuera (Madrid)", !Geo.tileIntersects(z, mx2, my2, a1, o1, a2, o2));
        check("tesela de borde a bajo zoom", Geo.tileIntersects(2, 0, 1, a1, o1, a2, o2) && !Geo.tileIntersects(2, 2, 1, a1, o1, a2, o2));
    }

    static void placeStoreTests() throws Exception {
        java.io.File dir = java.nio.file.Files.createTempDirectory("lugares").toFile();
        java.io.File f = new java.io.File(dir, "lugares.json");
        com.webgdl.mapa.search.PlaceStore st = new com.webgdl.mapa.search.PlaceStore(f, false);
        check("vacío al inicio", st.saved().isEmpty() && st.history().isEmpty() && !f.exists());
        Place a1 = new Place("Taller \"Don Pepe\"\n2", "Calle 1 \\ esquina", 20.6700, -103.3500);
        st.save(a1, com.webgdl.mapa.search.PlaceStore.PLACE);
        st.save(new Place("Oficina", "", 20.7000, -103.4000), com.webgdl.mapa.search.PlaceStore.WORK);
        st.save(new Place("Mi casa", "Col. Centro", 20.6500, -103.3000), com.webgdl.mapa.search.PlaceStore.HOME);
        List<com.webgdl.mapa.search.PlaceStore.Saved> sv = st.saved();
        check("orden: Casa, Trabajo, resto", sv.size() == 3 && sv.get(0).place.name.equals("Mi casa") && sv.get(1).place.name.equals("Oficina") && sv.get(2).kind == 0);
        check("encontrar a menos de 25 m", st.find(20.67005, -103.35005) != null && st.find(20.6705, -103.3500) == null);
        // guardar en el mismo punto = renombrar, no duplicar
        st.save(new Place("Taller", "Calle 1", 20.67001, -103.35001), com.webgdl.mapa.search.PlaceStore.PLACE);
        check("renombrar sin duplicar", st.savedCount() == 3 && st.find(20.67, -103.35).place.name.equals("Taller"));
        // Casa es única: otra Casa degrada la anterior a Lugar
        st.save(new Place("Casa nueva", "", 20.6000, -103.2000), com.webgdl.mapa.search.PlaceStore.HOME);
        check("solo una Casa", st.ofKind(com.webgdl.mapa.search.PlaceStore.HOME).place.name.equals("Casa nueva") && st.find(20.65, -103.30).kind == 0);
        check("nombre vacío", st.save(new Place("  ", "", 21, -104), 0).place.name.equals("Lugar guardado"));
        st.remove(st.find(21, -104));
        check("quitar", st.savedCount() == 4 && st.find(21, -104) == null);
        // historial
        long t0 = 1_700_000_000_000L;
        st.visit(new Place("Plaza", "", 20.68, -103.36), t0);
        st.visit(new Place("Estadio", "", 20.70, -103.46), t0 + 1000);
        st.visit(new Place("Plaza del Sol", "", 20.68030, -103.36), t0 + 2000);   // 33 m: el mismo destino
        List<com.webgdl.mapa.search.PlaceStore.Visit> h = st.history();
        check("historial sin duplicar y al frente", h.size() == 2 && h.get(0).place.name.equals("Plaza del Sol") && h.get(0).count == 2 && h.get(0).last == t0 + 2000 && h.get(1).count == 1);
        for (int i = 0; i < 130; i++) st.visit(new Place("D" + i, "", 10 + i * 0.01, -100), t0 + 5000 + i);
        check("historial con tope", st.history().size() == com.webgdl.mapa.search.PlaceStore.MAX_HISTORY && st.history().get(0).place.name.equals("D129"));
        st.remove(st.history().get(0));
        check("quitar del historial", st.history().get(0).place.name.equals("D128"));
        // se recupera del archivo tal cual
        com.webgdl.mapa.search.PlaceStore st2 = new com.webgdl.mapa.search.PlaceStore(f, false);
        check("persistencia: guardados", st2.savedCount() == 4 && st2.find(20.67, -103.35).place.name.equals("Taller") && st2.ofKind(com.webgdl.mapa.search.PlaceStore.WORK).place.name.equals("Oficina"));
        check("persistencia: caracteres especiales", st2.find(20.6, -103.2).place.name.equals("Casa nueva"));
        st.save(a1, 0);
        st2 = new com.webgdl.mapa.search.PlaceStore(f, false);
        check("persistencia: comillas y saltos", st2.find(20.67, -103.35).place.name.equals(a1.name) && st2.find(20.67, -103.35).place.detail.equals(a1.detail));
        check("persistencia: historial", st2.history().size() == 99 && st2.history().get(0).count == 1);
        st.clearHistory();
        check("borrar historial", new com.webgdl.mapa.search.PlaceStore(f, false).history().isEmpty());
        // archivo dañado: se aparta y se empieza vacío
        java.nio.file.Files.write(f.toPath(), "{\"guardados\":[{\"n\":".getBytes("UTF-8"));
        com.webgdl.mapa.search.PlaceStore st3 = new com.webgdl.mapa.search.PlaceStore(f, false);
        check("archivo dañado", st3.savedCount() == 0 && st3.lastError() != null && new java.io.File(f.getPath() + ".bad").exists());
        // migración desde la versión 1.1
        List<Place> fav = new ArrayList<>(), rec = new ArrayList<>();
        fav.add(new Place("Fav1", "", 19.4, -99.1)); fav.add(new Place("Fav2", "", 19.5, -99.2));
        rec.add(new Place("Rec1", "", 19.6, -99.3)); rec.add(new Place("Rec1 bis", "", 19.6001, -99.3));
        st3.migrate(fav, rec);
        com.webgdl.mapa.search.PlaceStore st4 = new com.webgdl.mapa.search.PlaceStore(f, false);
        check("migración", st4.savedCount() == 2 && st4.saved().get(0).place.name.equals("Fav1") && st4.history().size() == 1 && st4.history().get(0).last == 0);
        // asíncrono: la última escritura gana
        java.io.File f2 = new java.io.File(dir, "async.json");
        com.webgdl.mapa.search.PlaceStore as = new com.webgdl.mapa.search.PlaceStore(f2, true);
        for (int i = 0; i < 50; i++) as.save(new Place("L" + i, "", 30 + i * 0.01, -100), 0);
        for (int i = 0; i < 100 && new com.webgdl.mapa.search.PlaceStore(f2, false).savedCount() != 50; i++) Thread.sleep(20);
        check("escritura asíncrona completa", new com.webgdl.mapa.search.PlaceStore(f2, false).savedCount() == 50);
        // fechas
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(2026, 10, 20, 14, 5, 0);
        long now = c.getTimeInMillis();
        check("fecha hoy", com.webgdl.mapa.search.PlaceStore.when(now - 3600_000L, now).equals("Hoy 13:05"));
        check("fecha ayer", com.webgdl.mapa.search.PlaceStore.when(now - 86400_000L, now).equals("Ayer 14:05"));
        c.set(2026, 1, 3, 9, 0, 0);
        check("fecha del año", com.webgdl.mapa.search.PlaceStore.when(c.getTimeInMillis(), now).equals("3 feb"));
        c.set(2025, 11, 31, 9, 0, 0);
        check("fecha de otro año", com.webgdl.mapa.search.PlaceStore.when(c.getTimeInMillis(), now).equals("31 dic 2025"));
        check("sin fecha", com.webgdl.mapa.search.PlaceStore.when(0, now).equals("Sin fecha"));
    }

    public static void main(String[] a) throws Exception {
        // --- geometría
        near("x de 0", Geo.lonToX(0), 0.5, 1e-12);
        near("y de 0", Geo.latToY(0), 0.5, 1e-12);
        near("ida y vuelta lat", Geo.yToLat(Geo.latToY(20.6736)), 20.6736, 1e-9);
        near("ida y vuelta lon", Geo.xToLon(Geo.lonToX(-103.344)), -103.344, 1e-9);
        near("1 grado de latitud", Geo.dist(20, -103, 21, -103), 111195, 30);
        near("rumbo norte", Geo.bearing(20, -103, 21, -103), 0, 0.01);
        near("rumbo este", Geo.bearing(0, 0, 0, 1), 90, 0.01);
        near("rumbo oeste", Geo.bearing(0, 0, 0, -1), 270, 0.01);
        near("diferencia angular", Geo.angleDiff(10, 350), 20, 1e-9);
        near("diferencia angular 2", Geo.angleDiff(350, 10), -20, 1e-9);
        double[] p = Geo.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5);
        check("polilínea: 3 puntos", p.length == 6);
        near("polilínea lat0", p[0], 38.5, 1e-9); near("polilínea lon0", p[1], -120.2, 1e-9);
        near("polilínea lat2", p[4], 43.252, 1e-9); near("polilínea lon2", p[5], -126.453, 1e-9);
        check("distancia corta", Geo.formatDist(42).equals("40 m"));
        check("distancia media", Geo.formatDist(320).equals("300 m"));
        check("distancia km", Geo.formatDist(2340).equals("2.3 km"));
        check("distancia larga", Geo.formatDist(15400).equals("15 km"));
        check("tiempo", Geo.formatTime(200).equals("3 min") && Geo.formatTime(3900).equals("1 h 5 min"));

        // --- JSON
        Object j = Json.parse(" {\"a\":[1,2.5,-3e2],\"b\":\"x\\n\\u00e9\\\"\",\"c\":null,\"d\":true,\"e\":{}} ");
        check("json arreglo", Json.arr(Json.get(j, "a")).size() == 3 && Json.arr(Json.get(j, "a")).get(2).equals(-300.0));
        check("json cadena", Json.str(j, "b").equals("x\né\""));
        check("json nulo/booleano", Json.get(j, "c") == null && Boolean.TRUE.equals(Json.get(j, "d")));
        for (String badJson : new String[]{"", "{", "[1,]", "{\"a\"}", "\"x", "nul", "{} x", "[1 2]"}) {
            boolean threw = false;
            try { Json.parse(badJson); } catch (IllegalArgumentException e) { threw = true; }
            check("json inválido rechazado: " + badJson, threw);
        }

        // --- ruta
        Route r = Route.parseOsrm(fixture());
        check("ruta: 3 maniobras", r.steps.length == 3);
        check("ruta: puntos sin duplicar", r.size() == 16 + 8);
        near("ruta: distancia", r.distance, 2300, 5);
        near("ruta: maniobra 2 a 1500 m", r.steps[1].along, 1500, 3);
        near("ruta: llegada al final", r.steps[2].along, r.distance, 0.01);
        near("ruta: tiempo restante al inicio", r.remainingTime(0), 200, 0.01);
        near("ruta: tiempo restante a media ruta", r.remainingTime(1500), 80, 1);
        near("ruta: tiempo restante al final", r.remainingTime(r.distance), 0, 0.01);
        check("texto salida", Instructions.text(r.steps[0]).equals("Sal hacia el norte por Av. Norte"));
        check("texto vuelta", Instructions.text(r.steps[1]).equals("Gira a la derecha en Calle Este"));
        check("texto llegada", Instructions.text(r.steps[2]).equals("Tu destino está a la izquierda"));
        check("clip vuelta", "der".equals(Instructions.clip(r.steps[1])) && Instructions.icon(r.steps[1]) == Instructions.I_RIGHT);
        Route.Step g = new Route.Step(); g.type = "roundabout"; g.exit = 2; g.name = "Av. México";
        check("glorieta", Instructions.text(g).equals("En la glorieta, toma la segunda salida hacia Av. México") && "glor2".equals(Instructions.clip(g)));
        g = new Route.Step(); g.type = "new name"; g.modifier = "straight"; g.name = "Calle 5";
        check("cambio de nombre sin voz", Instructions.clip(g) == null && Instructions.text(g).equals("Continúa por Calle 5"));
        g = new Route.Step(); g.type = "off ramp"; g.modifier = "slight right";
        check("salida derecha", "salida_der".equals(Instructions.clip(g)) && Instructions.text(g).equals("Toma la salida a la derecha"));
        g = new Route.Step(); g.type = "turn"; g.modifier = "uturn";
        check("vuelta en U", "u".equals(Instructions.clip(g)) && Instructions.text(g).equals("Da vuelta en U"));
        boolean noRoute = false;
        try { Route.parseOsrm("{\"code\":\"NoRoute\",\"message\":\"x\"}"); } catch (Route.NoRouteException e) { noRoute = true; }
        check("sin ruta", noRoute);
        boolean garbage = false;
        try { Route.parseOsrm("<html>502</html>"); } catch (java.io.IOException e) { garbage = true; }
        check("respuesta basura", garbage);
        check("url de ruta", Router.url("https://x/", 20.5, -103.25, 21, -104).equals("https://x/-103.250000,20.500000;-104.000000,21.000000?overview=false&geometries=polyline6&steps=true&alternatives=false"));

        // --- navegación simulada a 50 km/h con ruido de GPS
        Navigator nav = new Navigator(r);
        List<String> said = new ArrayList<>();
        java.util.Random rnd = new java.util.Random(7);
        boolean arrived = false, everOff = false;
        double maxOff = 0, lastRemaining = 1e9; boolean monotone = true; int stepAtMid = -9;
        for (double d = 0; d <= r.distance + 20 && !arrived; d += 13.9) {
            double dd = Math.min(d, r.distance);
            int i = 0; while (i < r.size() - 2 && r.cum[i + 1] < dd) i++;
            double t = (dd - r.cum[i]) / (r.cum[i + 1] - r.cum[i]);
            double la = r.lat[i] + (r.lat[i + 1] - r.lat[i]) * t + rnd.nextGaussian() * 4 / 111195.0;
            double lo = r.lon[i] + (r.lon[i + 1] - r.lon[i]) * t + rnd.nextGaussian() * 4 / 104000.0;
            Navigator.State s = nav.update(la, lo, 8f, 13.9f);
            if (s.speak != null) said.add(String.join("+", s.speak) + "@" + Math.round(s.distToStep / 50.0) * 50);
            everOff |= s.offRoute; maxOff = Math.max(maxOff, s.offDistance);
            if (s.remaining > lastRemaining + 15) monotone = false;
            lastRemaining = s.remaining;
            if (Math.abs(d - 700) < 7) { stepAtMid = s.step; near("rumbo en el primer tramo", s.bearing, 0, 1); }
            if (Math.abs(d - 1900) < 7) near("rumbo en el segundo tramo", s.bearing, 90, 1);
            arrived = s.arrived;
        }
        System.out.println("avisos: " + said);
        check("llega", arrived);
        check("nunca fuera de ruta", !everOff && maxOff < 25);
        check("avance monótono", monotone);
        check("próxima maniobra = vuelta", stepAtMid == 1);
        check("secuencia de avisos", said.toString().equals("[en_1km+der@1100, en_500+der@550, der@50, en_500+destino@550, llegada@0]"));

        // --- desvío: sigue derecho en vez de girar
        nav = new Navigator(r);
        int offAt = -1;
        for (int k = 0; k < 40 && offAt < 0; k++) {
            double la = LA1 - 100 / 111195.0 + k * 13.9 / 111195.0;   // pasa el cruce y sigue al norte
            Navigator.State s = nav.update(la, LO0, 8f, 13.9f);
            if (s.offRoute) { offAt = k; near("posición real al desviarse", s.lat, la, 1e-9); }
        }
        check("detecta el desvío en pocos segundos (" + offAt + ")", offAt >= 8 && offAt <= 16);
        // un salto aislado de GPS no cuenta como desvío
        nav = new Navigator(r);
        nav.update(LA0 + 0.001, LO0, 8f, 10f);
        Navigator.State jump = nav.update(LA0 + 0.0011, LO0 + 0.002, 8f, 10f);
        Navigator.State back = nav.update(LA0 + 0.0012, LO0, 8f, 10f);
        check("salto aislado no es desvío", !jump.offRoute && !jump.onRoute && back.onRoute && !back.offRoute);
        // empezar a media ruta (recálculo o reanudación): se ubica bien
        nav = new Navigator(r);
        Navigator.State mid = nav.update(LA1, LO0 + 0.004, 8f, 10f);
        check("se ubica a media ruta", mid.onRoute && mid.along > 1800 && mid.step == 2);

        // --- búsqueda
        List<Place> pl = Geocoder.parseNominatim("[{\"place_id\":1,\"lat\":\"20.6767\",\"lon\":\"-103.3475\",\"name\":\"Catedral de Guadalajara\",\"display_name\":\"Catedral de Guadalajara, Avenida Fray Antonio Alcalde, Centro, Guadalajara, Jalisco, 44100, México\"},"
                + "{\"lat\":\"20.1\",\"lon\":\"-103.2\",\"name\":\"\",\"display_name\":\"123, Calle Morelos, Chapala, Jalisco, 45900, México\"},{\"lat\":\"x\"}]");
        check("nominatim: 2 lugares", pl.size() == 2);
        check("nominatim: nombre y detalle", pl.get(0).name.equals("Catedral de Guadalajara") && pl.get(0).detail.equals("Avenida Fray Antonio Alcalde, Centro, Guadalajara, Jalisco"));
        near("nominatim: lat", pl.get(0).lat, 20.6767, 1e-9);
        check("nominatim: dirección con número", pl.get(1).name.equals("Calle Morelos 123") && pl.get(1).detail.equals("Chapala, Jalisco, México"));
        check("nominatim vacío", Geocoder.parseNominatim("[]").isEmpty());
        pl = Geocoder.parsePhoton("{\"features\":[{\"geometry\":{\"coordinates\":[-99.1332,19.4326],\"type\":\"Point\"},\"properties\":{\"name\":\"Zócalo\",\"city\":\"Ciudad de México\",\"country\":\"México\"}},{\"geometry\":{},\"properties\":{}}]}");
        check("photon", pl.size() == 1 && pl.get(0).name.equals("Zócalo") && pl.get(0).detail.equals("Ciudad de México, México") && Math.abs(pl.get(0).lat - 19.4326) < 1e-9);
        // tipos de lugar, comparación sin acentos y orden de resultados
        pl = Geocoder.parseNominatim("[{\"lat\":\"20.7\",\"lon\":\"-103.4\",\"name\":\"Pemex\",\"category\":\"amenity\",\"type\":\"fuel\",\"display_name\":\"Pemex, Av. Patria, Zapopan, Jalisco, México\"}]");
        check("tipo en nominatim", pl.get(0).detail.equals("Gasolinera · Av. Patria, Zapopan, Jalisco, México"));
        pl = Geocoder.parsePhoton("{\"features\":[{\"geometry\":{\"coordinates\":[-103.4,20.7]},\"properties\":{\"name\":\"Farmacia Guadalajara\",\"osm_key\":\"amenity\",\"osm_value\":\"pharmacy\",\"street\":\"Av. México\",\"housenumber\":\"2500\",\"city\":\"Guadalajara\"}}]}");
        check("tipo en photon sin repetir", pl.get(0).detail.equals("Av. México 2500, Guadalajara"));
        check("sin acentos", Geocoder.fold("  Órgano de MÉXICO ñ ").equals("organo de mexico n"));
        List<Place> near = new ArrayList<>(), ph = new ArrayList<>(), far = new ArrayList<>();
        near.add(new Place("Oxxo Centro", "", 20.6701, -103.3501));
        ph.add(new Place("OXXO centro", "", 20.6702, -103.3502));          // duplicado del anterior
        ph.add(new Place("Oxxo Chapalita", "", 20.665, -103.40));
        far.add(new Place("Oxxo Monterrey", "", 25.67, -100.31));
        ph.add(new Place("Oxxo Tijuana", "", 32.5, -117.0));
        List<Place> rk = Geocoder.rank(near, ph, far, 20.67, -103.35);
        check("orden: cercano primero, sin duplicados", rk.size() == 4 && rk.get(0).name.equals("Oxxo Centro") && rk.get(1).name.equals("Oxxo Chapalita"));
        double[] pa = new double[2];
        check("punto sobre la ruta", r.pointAt(750, pa) == 7 && Math.abs(pa[0] - (LA0 + 750 / 111195.0)) < 1e-5 && Math.abs(pa[1] - LO0) < 1e-9);
        r.pointAt(1e9, pa);
        check("punto más allá del final", Math.abs(pa[1] - LO1) < 1e-6 && r.pointAt(-5, pa) == 0);
        Place c = Geocoder.parseCoords(" 20.6736, -103.344 ");
        check("coordenadas", c != null && Math.abs(c.lat - 20.6736) < 1e-9 && Math.abs(c.lon + 103.344) < 1e-9);
        check("no coordenadas", Geocoder.parseCoords("Calle 5 de Mayo 20") == null && Geocoder.parseCoords("95, 10") == null && Geocoder.parseCoords("") == null);
        c = Geocoder.parseUri("geo:20.6736,-103.344?z=15");
        check("geo: simple", c != null && Math.abs(c.lat - 20.6736) < 1e-9);
        c = Geocoder.parseUri("geo:0,0?q=20.6736,-103.344(Casa+de+Ana)");
        check("geo: con etiqueta", c != null && c.name.equals("Casa de Ana") && Math.abs(c.lon + 103.344) < 1e-9);
        c = Geocoder.parseUri("geo:0,0?q=Av.%20Vallarta%201234%2C%20Guadalajara");
        check("geo: texto", c != null && c.detail.equals("?") && c.name.equals("Av. Vallarta 1234, Guadalajara"));
        c = Geocoder.parseUri("google.navigation:q=20.5,-103.1&mode=d");
        check("google.navigation coordenadas", c != null && !c.detail.equals("?") && Math.abs(c.lat - 20.5) < 1e-9);
        c = Geocoder.parseUri("google.navigation:q=Plaza+del+Sol");
        check("google.navigation texto", c != null && c.detail.equals("?") && c.name.equals("Plaza del Sol"));
        check("enlace vacío", Geocoder.parseUri("geo:0,0") == null && Geocoder.parseUri(null) == null && Geocoder.parseUri("geo:abc") == null);
        Place rt = Place.unpack(new Place("Casa, la de\nAna", "Calle 1", 20.5, -103.25).pack());
        check("guardar lugar", rt != null && rt.name.equals("Casa, la de\nAna") && rt.lat == 20.5 && rt.lon == -103.25 && Place.unpack("x") == null);

        placeStoreTests();
        offlineTests();
        System.out.println(ok + " pruebas correctas, " + bad + " fallas");
        if (bad > 0) System.exit(1);
    }
}
