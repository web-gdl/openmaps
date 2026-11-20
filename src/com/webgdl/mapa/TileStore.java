package com.webgdl.mapa;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import com.webgdl.mapa.net.Http;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicLong;

/** Teselas del mapa: memoria (RGB_565) → disco → red. Lo último pedido se carga primero. */
final class TileStore {
    interface Listener { void onTileLoaded(); }

    /** Fuentes de mapa (hoy solo OpenStreetMap; la estructura admite añadir otras). */
    static final int OSM = 0;
    private static final String[] URLS = {"https://tile.openstreetmap.org/{z}/{x}/{y}.png"};
    private static final String[] DIRS = {"osm"};
    static final long DISK_LIMIT = 300L << 20;
    private final java.util.concurrent.atomic.AtomicInteger[] okCount = new java.util.concurrent.atomic.AtomicInteger[1];
    private final java.util.concurrent.atomic.AtomicInteger[] failCount = new java.util.concurrent.atomic.AtomicInteger[1];
    private static final long STALE_MS = 30L * 24 * 3600 * 1000;
    private static final int MAX_QUEUE = 48;

    private final LruCache<Long, Bitmap> mem;
    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private final HashSet<Long> pending = new HashSet<>();
    private final ArrayDeque<Long> diskQ = new ArrayDeque<>(), netQ = new ArrayDeque<>();
    private final HashMap<Long, Long> failed = new HashMap<>();
    private final AtomicLong diskBytes = new AtomicLong(-1);
    private volatile Listener listener;
    private volatile String lastError;
    private volatile long lastErrorAt;
    private boolean notifyPosted;
    private long lastTrim;

    TileStore(Context c) {
        File ext = null;
        try { ext = c.getExternalCacheDir(); } catch (RuntimeException ignored) { }
        dir = new File(ext != null ? ext : c.getCacheDir(), "teselas");
        long budget = Math.min(Runtime.getRuntime().maxMemory() / 4, 32L << 20);
        mem = new LruCache<Long, Bitmap>((int) Math.max(budget, 8L << 20)) {
            @Override protected int sizeOf(Long k, Bitmap b) { return b.getByteCount(); }
        };
        start("teselas-disco", new Runnable() { public void run() { scan(); diskLoop(); } });
        start("teselas-red-1", new Runnable() { public void run() { netLoop(); } });
        start("teselas-red-2", new Runnable() { public void run() { netLoop(); } });
        for (int i = 0; i < okCount.length; i++) { okCount[i] = new java.util.concurrent.atomic.AtomicInteger(); failCount[i] = new java.util.concurrent.atomic.AtomicInteger(); }
    }
    private static void start(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
    }

    static long key(int src, int z, int x, int y) { return ((long) src << 61) | ((long) z << 56) | ((long) x << 28) | y; }
    private static int ks(long k) { return (int) (k >>> 61); }
    private static int kz(long k) { return (int) ((k >>> 56) & 31); }
    private static int kx(long k) { return (int) ((k >>> 28) & 0xfffffff); }
    private static int ky(long k) { return (int) (k & 0xfffffff); }
    /** La fuente no ha entregado ni una tesela y el servidor la rechazó varias veces (no cuenta estar sin internet). */
    boolean unreachable(int src) { return okCount[src].get() == 0 && failCount[src].get() >= 6; }

    void setListener(Listener l) { listener = l; }
    Bitmap peek(int src, int z, int x, int y) { return mem.get(key(src, z, x, y)); }
    Bitmap get(int src, int z, int x, int y) {
        long k = key(src, z, x, y);
        Bitmap b = mem.get(k);
        if (b != null) return b;
        synchronized (lock) {
            if (pending.contains(k)) return null;
            Long f = failed.get(k);
            if (f != null) {
                if (System.currentTimeMillis() - f < 15000) return null;
                failed.remove(k);
            }
            pending.add(k);
            diskQ.addLast(k);
            while (diskQ.size() > MAX_QUEUE) pending.remove(diskQ.pollFirst());
            lock.notifyAll();
        }
        return null;
    }
    void trimMemory() { mem.trimToSize(mem.maxSize() / 3); }
    long diskBytes() { return Math.max(0, diskBytes.get()); }
    /** Último fallo de red reciente (para avisar al usuario), o null. */
    String recentError() { return System.currentTimeMillis() - lastErrorAt < 20000 ? lastError : null; }

    void clearDisk(final Runnable done) {
        start("teselas-borrar", new Runnable() { public void run() {
            delete(dir);
            diskBytes.set(0);
            mem.evictAll();
            main.post(done);
        } });
    }
    private static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File c : l) delete(c);
        f.delete();
    }

    private File file(long k) { return new File(dir, DIRS[ks(k)] + "/" + kz(k) + "/" + kx(k) + "/" + ky(k) + ".png"); }

    private void diskLoop() {
        BitmapFactory.Options o = options();
        while (true) {
            long k;
            synchronized (lock) {
                while (diskQ.isEmpty()) { try { lock.wait(); } catch (InterruptedException e) { return; } }
                k = diskQ.pollLast();
            }
            boolean toNet = true;
            try {
                File f = file(k);
                if (f.length() > 0) {
                    Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                    if (b != null) {
                        mem.put(k, b);
                        loaded();
                        toNet = System.currentTimeMillis() - f.lastModified() > STALE_MS;
                    } else f.delete();
                }
            } catch (Throwable t) { /* OOM u otro: se reintenta por red */ }
            synchronized (lock) {
                if (toNet) {
                    netQ.addLast(k);
                    while (netQ.size() > MAX_QUEUE) pending.remove(netQ.pollFirst());
                    lock.notifyAll();
                } else pending.remove(k);
            }
        }
    }

    private void netLoop() {
        BitmapFactory.Options o = options();
        while (true) {
            long k;
            synchronized (lock) {
                while (netQ.isEmpty()) { try { lock.wait(); } catch (InterruptedException e) { return; } }
                k = netQ.pollLast();
            }
            boolean ok = false;
            try {
                String url = URLS[ks(k)].replace("{s}", String.valueOf("abcd".charAt((kx(k) + ky(k)) & 3)))
                        .replace("{z}", String.valueOf(kz(k))).replace("{x}", String.valueOf(kx(k))).replace("{y}", String.valueOf(ky(k)));
                byte[] data = Http.get(url, 2 << 20, 12000);
                Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                if (b != null) {
                    mem.put(k, b);
                    ok = true;
                    okCount[ks(k)].incrementAndGet();
                    loaded();
                    save(k, data);
                }
            } catch (Throwable t) {
                lastError = Errors.message(t);
                lastErrorAt = System.currentTimeMillis();
                boolean rejected = t instanceof Http.StatusException || t instanceof javax.net.ssl.SSLException;
                if (rejected && failCount[ks(k)].incrementAndGet() <= 3) Diag.log("tesela " + DIRS[ks(k)], t);
            }
            synchronized (lock) {
                pending.remove(k);
                if (!ok) failed.put(k, System.currentTimeMillis());
                if (failed.size() > 400) failed.clear();
            }
            if (!ok) loaded();   // para que la vista muestre el aviso
        }
    }

    private void save(long k, byte[] data) {
        try {
            File f = file(k);
            File p = f.getParentFile();
            if (!p.isDirectory() && !p.mkdirs() && !p.isDirectory()) return;
            long old = f.length();
            File tmp = new File(p, f.getName() + ".tmp" + Thread.currentThread().getId());
            FileOutputStream out = new FileOutputStream(tmp);
            try { out.write(data); } finally { out.close(); }
            if (!tmp.renameTo(f)) { tmp.delete(); return; }
            long total = diskBytes.addAndGet(data.length - old);
            long now = System.currentTimeMillis();
            if (total > DISK_LIMIT && now - lastTrim > 120000) { lastTrim = now; trimDisk(); }
        } catch (Exception ignored) { }
    }

    private void scan() {
        // restos de la 1.1.0: teselas de CARTO (ahora exige clave y entrega imágenes con marca de agua)
        delete(new File(dir, "voyager"));
        delete(new File(dir, "oscuro"));
        ArrayList<File> all = new ArrayList<>();
        long total = collect(dir, all);
        diskBytes.set(total);
        if (total > DISK_LIMIT) trimDisk();
    }
    private static long collect(File d, ArrayList<File> out) {
        long t = 0;
        File[] l = d.listFiles();
        if (l == null) return 0;
        for (File f : l) {
            if (f.isDirectory()) t += collect(f, out);
            else if (f.getName().contains(".tmp")) f.delete();
            else { out.add(f); t += f.length(); }
        }
        return t;
    }
    private synchronized void trimDisk() {
        ArrayList<File> all = new ArrayList<>();
        long total = collect(dir, all);
        final HashMap<File, Long> age = new HashMap<>();
        for (File f : all) age.put(f, f.lastModified());
        Collections.sort(all, new Comparator<File>() {
            public int compare(File a, File b) { return Long.compare(age.get(a), age.get(b)); }
        });
        long goal = DISK_LIMIT * 3 / 4;
        for (File f : all) {
            if (total <= goal) break;
            long len = f.length();
            if (f.delete()) total -= len;
        }
        diskBytes.set(total);
    }

    private static BitmapFactory.Options options() {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        o.inDither = false;
        return o;
    }
    private void loaded() {
        synchronized (this.failed) {
            if (notifyPosted) return;
            notifyPosted = true;
        }
        main.postDelayed(new Runnable() { public void run() {
            synchronized (failed) { notifyPosted = false; }
            Listener l = listener;
            if (l != null) l.onTileLoaded();
        } }, 40);
    }
}
