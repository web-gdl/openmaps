package com.webgdl.mapa.geo;

/** Web Mercator normalizado (x,y en 0..1) y geometría esférica básica. */
public final class Geo {
    private Geo() {}
    public static final double EARTH = 6371008.8;
    public static final double CIRC = 40075016.686;
    public static final double MAX_LAT = 85.05112878;

    public static double clampLat(double lat) { return Math.max(-MAX_LAT, Math.min(MAX_LAT, lat)); }
    public static double lonToX(double lon) { return (lon + 180.0) / 360.0; }
    public static double latToY(double lat) {
        double s = Math.sin(Math.toRadians(clampLat(lat)));
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
    }
    public static double xToLon(double x) { return x * 360.0 - 180.0; }
    public static double yToLat(double y) {
        return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y))));
    }
    /** Metros por unidad de mundo a esa latitud. */
    public static double metersPerUnit(double lat) { return CIRC * Math.cos(Math.toRadians(lat)); }

    public static double dist(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * EARTH * Math.asin(Math.min(1, Math.sqrt(a)));
    }
    /** Rumbo inicial en grados 0..360 (0 = norte, 90 = este). */
    public static double bearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        double b = Math.toDegrees(Math.atan2(y, x));
        return (b + 360) % 360;
    }
    /** Diferencia angular con signo en -180..180. */
    public static double angleDiff(double a, double b) {
        double d = (a - b) % 360;
        if (d > 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }
    /** Decodifica una polilínea codificada; devuelve lat,lon intercalados. */
    public static double[] decodePolyline(String s, int precision) {
        double f = Math.pow(10, precision);
        double[] out = new double[Math.max(16, s.length())];
        int n = 0, i = 0, len = s.length();
        long lat = 0, lon = 0;
        while (i < len) {
            long r = 0; int shift = 0, b;
            do { b = s.charAt(i++) - 63; r |= (long) (b & 0x1f) << shift; shift += 5; } while (b >= 0x20 && i < len);
            lat += (r & 1) != 0 ? ~(r >> 1) : (r >> 1);
            if (i >= len) break;
            r = 0; shift = 0;
            do { b = s.charAt(i++) - 63; r |= (long) (b & 0x1f) << shift; shift += 5; } while (b >= 0x20 && i < len);
            lon += (r & 1) != 0 ? ~(r >> 1) : (r >> 1);
            if (n + 2 > out.length) out = java.util.Arrays.copyOf(out, out.length * 2);
            out[n++] = lat / f; out[n++] = lon / f;
        }
        return java.util.Arrays.copyOf(out, n);
    }
    /** ¿La tesela z/x/y toca el rectángulo [minLat, maxLat] × [minLon, maxLon]? */
    public static boolean tileIntersects(int z, int x, int y, double minLat, double minLon, double maxLat, double maxLon) {
        double n = 1 << z;
        double west = xToLon(x / n), east = xToLon((x + 1) / n);
        double north = yToLat(y / n), south = yToLat((y + 1) / n);
        return south <= maxLat && north >= minLat && west <= maxLon && east >= minLon;
    }

    public static String formatDist(double m) {
        if (m < 995) {
            int r = m < 100 ? (int) (Math.round(m / 10.0) * 10) : (int) (Math.round(m / 50.0) * 50);
            return r + " m";
        }
        double km = m / 1000.0;
        if (km < 10) return String.format(java.util.Locale.US, "%.1f km", km);
        return Math.round(km) + " km";
    }
    public static String formatTime(double sec) {
        long min = Math.max(1, Math.round(sec / 60.0));
        if (min < 60) return min + " min";
        return (min / 60) + " h " + (min % 60) + " min";
    }
}
