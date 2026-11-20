package com.webgdl.mapa.route;

import com.webgdl.mapa.geo.Geo;
import com.webgdl.mapa.net.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Ruta de OSRM: geometría completa, distancias acumuladas y maniobras. */
public final class Route {
    public static final class Step {
        public String type = "", modifier = "", name = "";
        public int exit;
        public int index;          // primer punto de la maniobra en la geometría
        public double along;       // metros desde el inicio
        public double timeAt;      // segundos desde el inicio
        public double distance, duration, bearingAfter;
    }
    public static final class NoRouteException extends IOException {
        public NoRouteException(String m) { super(m); }
    }

    public final double[] lat, lon, cum;
    public final Step[] steps;
    public final double distance, duration;

    private Route(double[] lat, double[] lon, double[] cum, Step[] steps, double duration) {
        this.lat = lat; this.lon = lon; this.cum = cum; this.steps = steps;
        this.distance = cum.length == 0 ? 0 : cum[cum.length - 1];
        this.duration = duration;
    }
    public int size() { return lat.length; }

    /** Punto de la ruta a «along» metros del inicio; out = {lat, lon}. Devuelve el índice del tramo. */
    public int pointAt(double along, double[] out) {
        int n = lat.length;
        if (along <= 0) { out[0] = lat[0]; out[1] = lon[0]; return 0; }
        if (along >= distance) { out[0] = lat[n - 1]; out[1] = lon[n - 1]; return n - 2; }
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (cum[mid] <= along) lo = mid; else hi = mid; }
        double len = cum[lo + 1] - cum[lo], t = len < 1e-6 ? 0 : (along - cum[lo]) / len;
        out[0] = lat[lo] + (lat[lo + 1] - lat[lo]) * t;
        out[1] = this.lon[lo] + (this.lon[lo + 1] - this.lon[lo]) * t;
        return lo;
    }

    /** Segundos restantes desde la distancia recorrida «along». */
    public double remainingTime(double along) {
        for (int i = steps.length - 1; i >= 0; i--) {
            Step s = steps[i];
            if (along >= s.along) {
                double f = s.distance > 1 ? Math.min(1, (along - s.along) / s.distance) : 1;
                return Math.max(0, duration - (s.timeAt + s.duration * f));
            }
        }
        return duration;
    }

    public static Route parseOsrm(String json) throws IOException {
        Object root;
        try { root = Json.parse(json); } catch (RuntimeException e) { throw new IOException("respuesta no válida"); }
        String code = Json.str(root, "code");
        if (!"Ok".equals(code)) throw new NoRouteException(code);
        List<Object> routes = Json.arr(Json.get(root, "routes"));
        if (routes.isEmpty()) throw new NoRouteException("NoRoute");
        Object r = routes.get(0);
        double[] la = new double[256], lo = new double[256];
        int n = 0;
        List<Step> steps = new ArrayList<>();
        double time = 0;
        for (Object leg : Json.arr(Json.get(r, "legs"))) {
            for (Object st : Json.arr(Json.get(leg, "steps"))) {
                Step s = new Step();
                Object man = Json.get(st, "maneuver");
                s.type = Json.str(man, "type");
                s.modifier = Json.str(man, "modifier");
                s.exit = (int) Json.dbl(man, "exit", 0);
                s.bearingAfter = Json.dbl(man, "bearing_after", 0);
                s.name = Json.str(st, "name");
                if (s.name.isEmpty()) s.name = Json.str(st, "ref");
                s.distance = Json.dbl(st, "distance", 0);
                s.duration = Json.dbl(st, "duration", 0);
                s.timeAt = time;
                time += s.duration;
                double[] g = Geo.decodePolyline(Json.str(st, "geometry"), 6);
                int from = 0;
                if (n > 0 && g.length >= 2 && Math.abs(g[0] - la[n - 1]) < 1e-7 && Math.abs(g[1] - lo[n - 1]) < 1e-7) from = 2;
                s.index = from == 2 ? n - 1 : n;
                for (int i = from; i + 1 < g.length; i += 2) {
                    if (n > 0 && i > 0 && g[i] == la[n - 1] && g[i + 1] == lo[n - 1]) continue;
                    if (n == la.length) { la = java.util.Arrays.copyOf(la, n * 2); lo = java.util.Arrays.copyOf(lo, n * 2); }
                    la[n] = g[i]; lo[n] = g[i + 1]; n++;
                }
                if (s.index >= n) s.index = Math.max(0, n - 1);
                steps.add(s);
            }
        }
        if (n < 2 || steps.isEmpty()) throw new NoRouteException("NoRoute");
        la = java.util.Arrays.copyOf(la, n); lo = java.util.Arrays.copyOf(lo, n);
        double[] cum = new double[n];
        for (int i = 1; i < n; i++) cum[i] = cum[i - 1] + Geo.dist(la[i - 1], lo[i - 1], la[i], lo[i]);
        for (Step s : steps) s.along = cum[s.index];
        double dur = Json.dbl(r, "duration", time);
        return new Route(la, lo, cum, steps.toArray(new Step[0]), dur);
    }
}
