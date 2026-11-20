package com.webgdl.mapa.search;

public final class Place {
    public final String name, detail;
    public final double lat, lon;
    public Place(String name, String detail, double lat, double lon) {
        this.name = name == null ? "" : name; this.detail = detail == null ? "" : detail;
        this.lat = lat; this.lon = lon;
    }
    private static final char SEP = '\u001f';
    public String pack() { return name.replace(SEP, ' ') + SEP + detail.replace(SEP, ' ') + SEP + lat + SEP + lon; }
    public static Place unpack(String s) {
        if (s == null) return null;
        String[] p = s.split(String.valueOf(SEP), -1);
        if (p.length != 4) return null;
        try { return new Place(p[0], p[1], Double.parseDouble(p[2]), Double.parseDouble(p[3])); }
        catch (NumberFormatException e) { return null; }
    }
    public boolean same(Place o) { return o != null && Math.abs(lat - o.lat) < 1e-5 && Math.abs(lon - o.lon) < 1e-5; }
}
