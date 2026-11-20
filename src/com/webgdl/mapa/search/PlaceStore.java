package com.webgdl.mapa.search;

import com.webgdl.mapa.geo.Geo;
import com.webgdl.mapa.net.Json;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Lugares guardados (con nombre propio, Casa y Trabajo) e historial de destinos.
 * Se guardan en un archivo JSON con escritura atómica. Java puro, sin Android.
 */
public final class PlaceStore {
    public static final int PLACE = 0, HOME = 1, WORK = 2;
    public static final int MAX_SAVED = 200, MAX_HISTORY = 100;
    /** Dos guardados a menos de esto son el mismo lugar. */
    static final double SAME_SAVED_M = 25;
    /** Un destino a menos de esto de otro del historial cuenta como el mismo. */
    static final double SAME_VISIT_M = 60;

    public static final class Saved {
        public final Place place;
        public final int kind;
        public final long created;
        Saved(Place p, int kind, long created) { this.place = p; this.kind = kind; this.created = created; }
    }
    public static final class Visit {
        public final Place place;
        public final long last;    // 0 = fecha desconocida (migrado de la versión anterior)
        public final int count;
        Visit(Place p, long last, int count) { this.place = p; this.last = last; this.count = count; }
    }

    private final File file;
    private final boolean async;
    private final List<Saved> saved = new ArrayList<>();      // más reciente primero
    private final List<Visit> history = new ArrayList<>();    // más reciente primero
    private final Object fileLock = new Object();
    private long seq, writtenSeq;
    private String pendingText;
    private long pendingSeq;
    private boolean writerBusy;
    private volatile String lastError;

    public PlaceStore(File file, boolean async) {
        this.file = file;
        this.async = async;
        load();
    }
    public String lastError() { return lastError; }

    // ------------------------------------------------------------------ consulta
    /** Guardados: Casa, Trabajo y luego el resto, del más reciente al más antiguo. */
    public synchronized List<Saved> saved() {
        List<Saved> l = new ArrayList<>(saved);
        Collections.sort(l, new Comparator<Saved>() {   // orden estable
            public int compare(Saved a, Saved b) { return rank(a.kind) - rank(b.kind); }
        });
        return l;
    }
    private static int rank(int kind) { return kind == HOME ? 0 : kind == WORK ? 1 : 2; }
    public synchronized List<Visit> history() { return new ArrayList<>(history); }
    public synchronized int savedCount() { return saved.size(); }

    /** Guardado más cercano a menos de 25 m, o null. */
    public synchronized Saved find(double lat, double lon) {
        int i = nearestSaved(lat, lon, SAME_SAVED_M);
        return i < 0 ? null : saved.get(i);
    }
    public synchronized Saved ofKind(int kind) {
        for (Saved s : saved) if (s.kind == kind) return s;
        return null;
    }

    // ------------------------------------------------------------------ guardados
    /** Guarda o actualiza un lugar (el nombre es el de p). Casa y Trabajo son únicos. */
    public synchronized Saved save(Place p, int kind) {
        if (kind != HOME && kind != WORK) kind = PLACE;
        String name = p.name.trim().isEmpty() ? "Lugar guardado" : p.name.trim();
        Place np = new Place(name, p.detail, p.lat, p.lon);
        if (kind != PLACE) {
            for (int i = 0; i < saved.size(); i++) {
                Saved s = saved.get(i);
                if (s.kind == kind) saved.set(i, new Saved(s.place, PLACE, s.created));
            }
        }
        int i = nearestSaved(p.lat, p.lon, SAME_SAVED_M);
        Saved ns;
        if (i >= 0) {
            ns = new Saved(np, kind, saved.get(i).created);
            saved.set(i, ns);
        } else {
            ns = new Saved(np, kind, System.currentTimeMillis());
            saved.add(0, ns);
            for (int k = saved.size() - 1; saved.size() > MAX_SAVED && k >= 0; k--)
                if (saved.get(k).kind == PLACE) saved.remove(k);
        }
        persist(false);
        return ns;
    }
    public synchronized void remove(Saved s) {
        if (s == null) return;
        for (int i = 0; i < saved.size(); i++) {
            if (saved.get(i).place.same(s.place)) { saved.remove(i); persist(false); return; }
        }
    }

    // ------------------------------------------------------------------ historial
    /** Anota un destino. Si ya estaba (a menos de 60 m), sube al principio y suma una vez. */
    public synchronized void visit(Place p, long when) {
        int count = 1;
        for (int i = 0; i < history.size(); i++) {
            Visit v = history.get(i);
            if (Geo.dist(v.place.lat, v.place.lon, p.lat, p.lon) < SAME_VISIT_M) {
                count = v.count + 1;
                history.remove(i);
                break;
            }
        }
        history.add(0, new Visit(p, when, count));
        while (history.size() > MAX_HISTORY) history.remove(history.size() - 1);
        persist(false);
    }
    public synchronized void remove(Visit v) {
        if (v == null) return;
        for (int i = 0; i < history.size(); i++) {
            if (history.get(i).place.same(v.place)) { history.remove(i); persist(false); return; }
        }
    }
    public synchronized void clearHistory() {
        if (history.isEmpty()) return;
        history.clear();
        persist(false);
    }

    /** Pasa los datos de la versión 1.1 (guardados y recientes en preferencias). Escribe de inmediato. */
    public synchronized void migrate(List<Place> favorites, List<Place> recents) {
        for (int i = favorites.size() - 1; i >= 0; i--) {
            Place p = favorites.get(i);
            if (nearestSaved(p.lat, p.lon, SAME_SAVED_M) < 0) saved.add(0, new Saved(p, PLACE, 0));
        }
        for (Place p : recents) {
            boolean dup = false;
            for (Visit v : history) if (Geo.dist(v.place.lat, v.place.lon, p.lat, p.lon) < SAME_VISIT_M) dup = true;
            if (!dup && history.size() < MAX_HISTORY) history.add(new Visit(p, 0, 1));
        }
        persist(true);
    }

    private int nearestSaved(double lat, double lon, double maxM) {
        int best = -1;
        double bd = maxM;
        for (int i = 0; i < saved.size(); i++) {
            Place q = saved.get(i).place;
            double d = Geo.dist(q.lat, q.lon, lat, lon);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    // ------------------------------------------------------------------ archivo
    private void load() {
        if (!file.exists()) return;
        try {
            byte[] buf = new byte[(int) Math.min(file.length(), 4 << 20)];
            FileInputStream in = new FileInputStream(file);
            int n = 0, r;
            try { while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r; }
            finally { in.close(); }
            Object root = Json.parse(new String(buf, 0, n, "UTF-8"));
            if (Json.obj(root) == null) throw new IllegalArgumentException("no es un objeto");
            for (Object o : Json.arr(Json.get(root, "guardados"))) {
                Place p = read(o);
                if (p != null) saved.add(new Saved(p, (int) Json.dbl(o, "k", PLACE), (long) Json.dbl(o, "t", 0)));
            }
            for (Object o : Json.arr(Json.get(root, "historial"))) {
                Place p = read(o);
                if (p != null) history.add(new Visit(p, (long) Json.dbl(o, "t", 0), Math.max(1, (int) Json.dbl(o, "c", 1))));
            }
        } catch (Exception e) {
            // archivo dañado: se aparta para no perderlo y se empieza de cero
            lastError = "lugares.json dañado: " + e.getMessage();
            saved.clear(); history.clear();
            File bad = new File(file.getPath() + ".bad");
            bad.delete();
            file.renameTo(bad);
        }
    }
    private static Place read(Object o) {
        double la = Json.dbl(o, "lat", Double.NaN), lo = Json.dbl(o, "lon", Double.NaN);
        if (Double.isNaN(la) || Double.isNaN(lo) || Math.abs(la) > 90 || Math.abs(lo) > 180) return null;
        return new Place(Json.str(o, "n"), Json.str(o, "d"), la, lo);
    }

    String toJson() {
        StringBuilder b = new StringBuilder(4096);
        b.append("{\"v\":1,\"guardados\":[");
        for (int i = 0; i < saved.size(); i++) {
            Saved s = saved.get(i);
            if (i > 0) b.append(',');
            place(b, s.place);
            b.append(",\"k\":").append(s.kind).append(",\"t\":").append(s.created).append('}');
        }
        b.append("],\"historial\":[");
        for (int i = 0; i < history.size(); i++) {
            Visit v = history.get(i);
            if (i > 0) b.append(',');
            place(b, v.place);
            b.append(",\"t\":").append(v.last).append(",\"c\":").append(v.count).append('}');
        }
        return b.append("]}").toString();
    }
    private static void place(StringBuilder b, Place p) {
        b.append("{\"n\":"); quote(b, p.name);
        b.append(",\"d\":"); quote(b, p.detail);
        b.append(String.format(Locale.US, ",\"lat\":%.7f,\"lon\":%.7f", p.lat, p.lon));
    }
    static void quote(StringBuilder b, String s) {
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c < 0x20) b.append(String.format(Locale.US, "\\u%04x", (int) c));
            else b.append(c);
        }
        b.append('"');
    }

    /** Escribe la foto actual; en modo asíncrono un hilo propio escribe solo la más reciente. */
    private void persist(boolean sync) {
        final String text = toJson();
        final long mySeq = ++seq;
        if (sync || !async) { write(text, mySeq); return; }
        synchronized (fileLock) {
            pendingText = text; pendingSeq = mySeq;
            if (writerBusy) return;
            writerBusy = true;
        }
        Thread t = new Thread(new Runnable() { public void run() {
            while (true) {
                String tx; long sq;
                synchronized (fileLock) {
                    if (pendingText == null) { writerBusy = false; return; }
                    tx = pendingText; sq = pendingSeq; pendingText = null;
                }
                write(tx, sq);
            }
        } }, "lugares");
        t.setDaemon(true);
        t.start();
    }
    private void write(String text, long sq) {
        synchronized (fileLock) {
            if (sq <= writtenSeq) return;   // ya se escribió algo más nuevo
            File tmp = new File(file.getPath() + ".tmp");
            try {
                File dir = file.getParentFile();
                if (dir != null && !dir.isDirectory()) dir.mkdirs();
                FileOutputStream out = new FileOutputStream(tmp);
                try {
                    out.write(text.getBytes("UTF-8"));
                    out.getFD().sync();
                } finally { out.close(); }
                if (!tmp.renameTo(file)) {
                    file.delete();
                    if (!tmp.renameTo(file)) throw new IOException("no se pudo reemplazar el archivo");
                }
                writtenSeq = sq;
                lastError = null;
            } catch (IOException e) {
                lastError = "no se pudo guardar: " + e.getMessage();
                tmp.delete();
            }
        }
    }

    // ------------------------------------------------------------------ textos
    private static final String[] MONTHS = {"ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic"};
    /** «Hoy 14:30», «Ayer 9:05», «12 nov», «3 feb 2025» o «Sin fecha». */
    public static String when(long t, long now) {
        if (t <= 0) return "Sin fecha";
        Calendar c = Calendar.getInstance(), n = Calendar.getInstance();
        c.setTimeInMillis(t); n.setTimeInMillis(now);
        String hm = String.format(Locale.US, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        if (sameDay(c, n)) return "Hoy " + hm;
        n.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(c, n)) return "Ayer " + hm;
        n.setTimeInMillis(now);
        String d = c.get(Calendar.DAY_OF_MONTH) + " " + MONTHS[c.get(Calendar.MONTH)];
        return c.get(Calendar.YEAR) == n.get(Calendar.YEAR) ? d : d + " " + c.get(Calendar.YEAR);
    }
    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
