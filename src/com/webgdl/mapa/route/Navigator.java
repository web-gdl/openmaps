package com.webgdl.mapa.route;

import com.webgdl.mapa.geo.Geo;

import java.util.ArrayList;
import java.util.List;

/** Seguimiento de la ruta: posición ajustada, siguiente maniobra, avisos y desvíos. Java puro. */
public final class Navigator {
    public static final class State {
        public double lat, lon, bearing;     // posición ajustada a la ruta y rumbo del tramo
        public double along, remaining, remainingTime, distToStep, offDistance;
        public int segment;                  // tramo actual de la geometría
        public int step = -1;                // índice de la próxima maniobra
        public boolean onRoute, offRoute, arrived;
        public List<String> speak;           // clips a reproducir, o null
    }

    public static final double ARRIVE_M = 35;
    private final Route r;
    private int seg;
    private int offCount;
    private boolean arrived;
    private final byte[] said;   // bits: 1=2 km, 2=1 km, 4=500 m, 8=200 m, 16=ahora
    private int announcedNext = -1;

    public Navigator(Route route) { r = route; said = new byte[route.steps.length]; }
    public Route route() { return r; }

    public State update(double lat, double lon, float accuracy, float speed) {
        State s = new State();
        int n = r.size();
        // 1) tramo más cercano: primero cerca del último, luego en toda la ruta
        double[] best = new double[3];
        int from = Math.max(0, seg - 3), to = from;
        while (to < n - 2 && (to - from < 40 || r.cum[to] - r.cum[seg] < 500)) to++;
        int bi = nearest(lat, lon, from, to, best);
        double limit = 45 + Math.min(Math.max(accuracy, 0), 30);
        if (best[0] > limit) {
            double[] g = new double[3];
            int gi = nearest(lat, lon, 0, n - 2, g);
            if (g[0] < 35) { bi = gi; best = g; }
        }
        s.offDistance = best[0];
        if (best[0] <= limit) { seg = bi; offCount = 0; s.onRoute = true; }
        else offCount++;
        s.offRoute = offCount >= 4;
        int i = s.onRoute ? bi : seg;
        double t = s.onRoute ? best[1] : 0;
        s.segment = i;
        double segLen = r.cum[i + 1] - r.cum[i];
        s.along = r.cum[i] + t * segLen;
        s.lat = r.lat[i] + (r.lat[i + 1] - r.lat[i]) * t;
        s.lon = r.lon[i] + (r.lon[i + 1] - r.lon[i]) * t;
        s.bearing = bearingAt(i);
        s.remaining = Math.max(0, r.distance - s.along);
        s.remainingTime = r.remainingTime(s.along);
        // 2) próxima maniobra
        Route.Step[] st = r.steps;
        int k = -1;
        for (int j = 1; j < st.length; j++) if (st[j].along > s.along + 3 || j == st.length - 1) { k = j; break; }
        s.step = k;
        s.distToStep = k < 0 ? s.remaining : Math.max(0, st[k].along - s.along);
        if (!s.onRoute) { s.lat = lat; s.lon = lon; return s; }
        // 3) llegada
        if (s.remaining <= ARRIVE_M && !arrived) {
            arrived = true; s.arrived = true;
            s.speak = list("llegada");
            return s;
        }
        s.arrived = arrived;
        // 4) avisos
        if (k > 0 && !arrived) s.speak = announce(k, s.distToStep, speed);
        return s;
    }

    private List<String> announce(int k, double d, float speed) {
        Route.Step step = r.steps[k];
        boolean last = k == r.steps.length - 1;
        String clip = last ? "destino" : Instructions.clip(step);
        if (clip == null) return null;
        double now = Math.max(35, Math.min(150, speed * 5.0));
        boolean first = announcedNext != k;   // acaba de convertirse en la próxima maniobra
        announcedNext = k;
        int f = said[k];
        if (last) {                           // el «has llegado» lo da la llegada real
            if ((f & 4) == 0 && d <= 550 && d >= 350) { said[k] |= 4; return list("en_500", clip); }
            return null;
        }
        if ((f & 16) == 0 && d <= now) { said[k] |= 31; return list(clip); }
        if ((f & 4) == 0 && d <= 550 && d >= 350 && d > now + 150) { said[k] |= 7; return list("en_500", clip); }
        if ((f & (4 | 8)) == 0 && d <= 240 && d >= 140 && d > now + 60) { said[k] |= 15; return list("en_200", clip); }
        if ((f & 1) == 0 && d <= 2100 && d >= 1700) { said[k] |= 3; return list("en_2km", clip); }
        if ((f & (1 | 2)) == 0 && d <= 1080 && d >= 800) { said[k] |= 3; return list("en_1km", clip); }
        // maniobra muy próxima a la anterior: avisar en cuanto pasa a ser la siguiente
        if (first && (f & 16) == 0 && d < 140 && d > now) { said[k] |= 31; return list(clip); }
        return null;
    }
    private static List<String> list(String... a) {
        List<String> l = new ArrayList<>(a.length);
        for (String x : a) l.add(x);
        return l;
    }

    private double bearingAt(int i) {
        int j = i + 1;
        // evita tramos de longitud casi nula
        while (j < r.size() - 1 && r.cum[j] - r.cum[i] < 3) j++;
        return Geo.bearing(r.lat[i], r.lon[i], r.lat[j], r.lon[j]);
    }

    /** Devuelve el índice del tramo más cercano; out = {distancia en m, fracción en el tramo, 0}. */
    private int nearest(double lat, double lon, int from, int to, double[] out) {
        double kx = Math.cos(Math.toRadians(lat)) * 111320.0, ky = 110540.0;
        double bestD = Double.MAX_VALUE, bestT = 0;
        int bi = from;
        for (int i = from; i <= to && i < r.size() - 1; i++) {
            double ax = (r.lon[i] - lon) * kx, ay = (r.lat[i] - lat) * ky;
            double bx = (r.lon[i + 1] - lon) * kx, by = (r.lat[i + 1] - lat) * ky;
            double dx = bx - ax, dy = by - ay;
            double l2 = dx * dx + dy * dy;
            double t = l2 < 1e-9 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / l2));
            double px = ax + dx * t, py = ay + dy * t;
            double d = px * px + py * py;
            if (d < bestD) { bestD = d; bestT = t; bi = i; }
        }
        out[0] = Math.sqrt(bestD); out[1] = bestT;
        return bi;
    }
}
