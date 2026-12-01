package com.webgdl.mapa.offline;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import com.webgdl.mapa.geo.Geo;

import org.mapsforge.core.graphics.TileBitmap;
import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.Tile;
import org.mapsforge.map.android.graphics.AndroidGraphicFactory;
import org.mapsforge.map.datastore.MultiMapDataStore;
import org.mapsforge.map.layer.cache.TileCache;
import org.mapsforge.map.layer.queue.Job;
import org.mapsforge.map.layer.renderer.DatabaseRenderer;
import org.mapsforge.map.layer.renderer.RendererJob;
import org.mapsforge.map.model.DisplayModel;
import org.mapsforge.map.model.common.Observer;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.rendertheme.XmlRenderTheme;
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback;
import org.mapsforge.map.rendertheme.XmlThemeResourceProvider;
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mapas sin conexión: archivos .map de Mapsforge (datos de OpenStreetMap) dibujados en el equipo.
 * Hay dos clases de mapa: los descargados por la app (en su carpeta propia) y los que el usuario
 * eligió de una memoria USB o SD (una ruta o un content://).
 */
public final class OfflineMaps {
    public interface Listener { void onMapsChanged(); }

    public static final class Info {
        public final String id;           // nombre de archivo (descargados), «file:…» o «content://…»
        public final String name;
        public final long bytes, date;
        public final boolean downloaded, enabled;
        public final double minLat, minLon, maxLat, maxLon;
        public final String error;        // no se pudo abrir, o null
        Info(String id, String name, long bytes, long date, boolean downloaded, boolean enabled,
             BoundingBox bb, String error) {
            this.id = id; this.name = name; this.bytes = bytes; this.date = date;
            this.downloaded = downloaded; this.enabled = enabled; this.error = error;
            minLat = bb == null ? 0 : bb.minLatitude; minLon = bb == null ? 0 : bb.minLongitude;
            maxLat = bb == null ? 0 : bb.maxLatitude; maxLon = bb == null ? 0 : bb.maxLongitude;
        }
        public boolean ok() { return error == null; }
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    public final File dir;
    private volatile List<Info> infos = new ArrayList<>();
    private volatile double[][] boxes = new double[0][];   // minLat, minLon, maxLat, maxLon de los activos
    private volatile int generation;
    private MultiMapDataStore store;
    private DatabaseRenderer renderer;
    private final List<ParcelFileDescriptor> fds = new ArrayList<>();
    private final Map<Integer, DisplayModel> models = new HashMap<>();
    private final Map<Integer, RenderThemeFuture> themes = new HashMap<>();
    private final Object lock = new Object();
    private boolean graphicsReady;
    public volatile Listener listener;

    public OfflineMaps(Context c, SharedPreferences p) {
        ctx = c.getApplicationContext();
        prefs = p;
        File ext = null;
        try { ext = ctx.getExternalFilesDir("mapas"); } catch (RuntimeException ignored) { }
        dir = ext != null ? ext : new File(ctx.getFilesDir(), "mapas");
        if (!dir.isDirectory()) dir.mkdirs();
    }

    public List<Info> list() { return infos; }
    public int generation() { return generation; }
    /** Hay al menos un mapa activo y sano. */
    public boolean active() { return boxes.length > 0; }

    /** ¿Algún mapa activo cubre la tesela z/x/y? Rápido: se llama por cada tesela visible. */
    public boolean covers(int z, int x, int y) {
        double[][] b = boxes;
        if (b.length == 0) return false;
        for (double[] r : b) if (Geo.tileIntersects(z, x, y, r[0], r[1], r[2], r[3])) return true;
        return false;
    }
    /** Primer mapa activo que contiene el punto, o null. */
    public Info at(double lat, double lon) {
        for (Info i : infos) if (i.enabled && i.ok() && lat >= i.minLat && lat <= i.maxLat && lon >= i.minLon && lon <= i.maxLon) return i;
        return null;
    }

    // ------------------------------------------------------------------ alta, baja y activación
    private List<String> external() {
        List<String> l = new ArrayList<>();
        for (String s : prefs.getString("mapas_ext", "").split("\n")) if (!s.isEmpty()) l.add(s);
        return l;
    }
    public void addExternal(String id) {
        List<String> l = external();
        if (!l.contains(id)) l.add(id);
        prefs.edit().putString("mapas_ext", join(l)).apply();
        setEnabled(id, true);
    }
    public void setEnabled(String id, boolean on) {
        List<String> off = new ArrayList<>();
        for (String s : prefs.getString("mapas_off", "").split("\n")) if (!s.isEmpty() && !s.equals(id)) off.add(s);
        if (!on) off.add(id);
        prefs.edit().putString("mapas_off", join(off)).apply();
        reload();
    }
    /** Quita el mapa de la lista; si lo descargó la app, también borra el archivo. */
    public void remove(Info i) {
        synchronized (lock) { closeLocked(); }
        if (i.downloaded) new File(dir, i.id).delete();
        else {
            List<String> l = external();
            l.remove(i.id);
            prefs.edit().putString("mapas_ext", join(l)).apply();
            if (i.id.startsWith("content://")) {
                try {
                    ctx.getContentResolver().releasePersistableUriPermission(Uri.parse(i.id),
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (RuntimeException ignored) { }
            }
        }
        reload();
    }
    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) { if (b.length() > 0) b.append('\n'); b.append(s); }
        return b.toString();
    }

    /** Vuelve a abrir todos los mapas. Puede tardar (lee los encabezados): llamar fuera del hilo principal. */
    public void reload() {
        List<Info> out = new ArrayList<>();
        List<double[]> act = new ArrayList<>();
        Set<String> off = new java.util.HashSet<>();
        for (String s : prefs.getString("mapas_off", "").split("\n")) if (!s.isEmpty()) off.add(s);
        synchronized (lock) {
            closeLocked();
            MultiMapDataStore ms = new MultiMapDataStore(MultiMapDataStore.DataPolicy.DEDUPLICATE);
            int opened = 0;
            List<String> ids = new ArrayList<>();
            File[] files = dir.listFiles();
            if (files != null) {
                List<String> names = new ArrayList<>();
                for (File f : files) if (f.isFile() && f.getName().endsWith(".map")) names.add(f.getName());
                Collections.sort(names);
                ids.addAll(names);
            }
            ids.addAll(external());
            for (String id : ids) {
                boolean downloaded = !id.contains(":");
                boolean on = !off.contains(id);
                String name = displayName(id);
                long bytes = 0, date = 0;
                BoundingBox bb = null;
                String err = null;
                MapFile mf = null;
                try {
                    if (downloaded || id.startsWith("file:")) {
                        File f = downloaded ? new File(dir, id) : new File(id.substring(5));
                        if (!f.canRead()) throw new IOException(f.exists() ? "sin permiso para leerlo" : "no se encuentra el archivo");
                        bytes = f.length();
                        mf = new MapFile(f, "es");
                    } else {
                        ParcelFileDescriptor pfd = ctx.getContentResolver().openFileDescriptor(Uri.parse(id), "r");
                        if (pfd == null) throw new IOException("no se puede abrir");
                        fds.add(pfd);
                        bytes = pfd.getStatSize();
                        mf = new MapFile(new FileInputStream(pfd.getFileDescriptor()), 0, "es");
                    }
                    bb = mf.boundingBox();
                    date = mf.getMapFileInfo().mapDate;
                    if (on) {
                        ms.addMapDataStore(mf, false, false);
                        act.add(new double[]{bb.minLatitude, bb.minLongitude, bb.maxLatitude, bb.maxLongitude});
                        opened++;
                    } else mf.close();
                } catch (Throwable t) {
                    err = message(t);
                    if (mf != null) { try { mf.close(); } catch (Throwable ignored) { } }
                }
                out.add(new Info(id, name, bytes, date, downloaded, on, bb, err));
            }
            if (opened > 0) {
                ensureGraphics();
                store = ms;
                renderer = new DatabaseRenderer(ms, AndroidGraphicFactory.INSTANCE, new KeyCache(), null, true, false, null);
            } else ms.close();
            infos = out;
            boxes = act.toArray(new double[0][]);
            generation++;
        }
        Listener l = listener;
        if (l != null) l.onMapsChanged();
    }

    private static String message(Throwable t) {
        String m = t.getMessage();
        if (t instanceof OutOfMemoryError) return "memoria insuficiente";
        if (m == null || m.isEmpty()) return "no es un mapa de Mapsforge válido";
        if (m.contains("invalid") || m.contains("magic") || m.contains("version")) return "no es un mapa de Mapsforge válido (" + m + ")";
        return m;
    }

    /** Nombre para mostrar: «México» para mexico.map; para content:// se pregunta al proveedor. */
    private String displayName(String id) {
        String file = id;
        if (id.startsWith("content://")) {
            file = id;
            try (android.database.Cursor c = ctx.getContentResolver().query(Uri.parse(id),
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) file = c.getString(0);
            } catch (RuntimeException ignored) { }
        }
        int slash = file.lastIndexOf('/');
        if (slash >= 0) file = file.substring(slash + 1);
        return MapCatalog.pretty(file);
    }

    private void closeLocked() {
        if (store != null) { try { store.close(); } catch (Throwable ignored) { } }
        store = null;
        renderer = null;
        for (ParcelFileDescriptor p : fds) { try { p.close(); } catch (IOException ignored) { } }
        fds.clear();
        for (RenderThemeFuture f : themes.values()) f.decrementRefCount();
        themes.clear();
        models.clear();
    }

    private void ensureGraphics() {
        if (graphicsReady) return;
        AndroidGraphicFactory.createInstance((android.app.Application) ctx);
        // la escala la decide la app (tamaño de tesela pedido), no la densidad de la pantalla
        DisplayModel.setDeviceScaleFactor(1f);
        graphicsReady = true;
    }

    // ------------------------------------------------------------------ dibujo
    /**
     * Dibuja la tesela z/x/y a «size» píxeles (256 × escala). Devuelve RGB_565 o null si no hay mapa.
     * Seguro para varios hilos (Mapsforge admite varios trabajadores con el mismo renderizador).
     */
    public Bitmap render(int z, int x, int y, int size) {
        DatabaseRenderer r;
        MultiMapDataStore ms;
        DisplayModel dm;
        RenderThemeFuture theme;
        synchronized (lock) {
            r = renderer; ms = store;
            if (r == null || ms == null) return null;
            dm = models.get(size);
            if (dm == null) {
                dm = new DisplayModel();
                dm.setFixedTileSize(size);
                dm.setUserScaleFactor(size / 256f);
                models.put(size, dm);
            }
            theme = themes.get(size);
            if (theme == null) {
                theme = new RenderThemeFuture(AndroidGraphicFactory.INSTANCE, new AssetTheme(ctx), dm);
                themes.put(size, theme);
            }
        }
        if (!theme.isDone()) synchronized (theme) { if (!theme.isDone()) theme.run(); }
        Tile tile = new Tile(x, y, (byte) z, size);
        TileBitmap tb = r.executeJob(new RendererJob(tile, ms, theme, dm, 1f, false, false));
        if (tb == null) return null;
        try {
            Bitmap src = AndroidGraphicFactory.getBitmap(tb);
            return src == null ? null : src.copy(Bitmap.Config.RGB_565, false);
        } finally {
            tb.decrementRefCount();
        }
    }

    /** Tema «default» de Mapsforge, leído de los assets del APK. */
    static final class AssetTheme implements XmlRenderTheme, XmlThemeResourceProvider {
        private final Context ctx;
        private XmlRenderThemeMenuCallback cb;
        AssetTheme(Context c) { ctx = c; }
        @Override public XmlRenderThemeMenuCallback getMenuCallback() { return cb; }
        @Override public String getRelativePathPrefix() { return ""; }
        @Override public InputStream getRenderThemeAsStream() throws IOException { return ctx.getAssets().open("mapsforge/default.xml"); }
        @Override public XmlThemeResourceProvider getResourceProvider() { return this; }
        @Override public void setMenuCallback(XmlRenderThemeMenuCallback c) { cb = c; }
        @Override public void setResourceProvider(XmlThemeResourceProvider p) { }
        @Override public InputStream createInputStream(String relativePath, String source) throws IOException {
            String s = source;
            if (s.startsWith("jar:")) s = s.substring(4);
            else if (s.startsWith("assets:")) s = s.substring(7);
            while (s.startsWith("/")) s = s.substring(1);
            return ctx.getAssets().open(s);
        }
    }

    /**
     * Mapsforge consulta esta caché para colocar los nombres que cruzan de una tesela a otra.
     * Solo recuerda qué teselas ya se dibujaron (los mapas de bits los guarda TileStore).
     */
    static final class KeyCache implements TileCache {
        private final LinkedHashMap<Job, Boolean> keys = new LinkedHashMap<Job, Boolean>(64, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Job, Boolean> e) { return size() > 160; }
        };
        @Override public synchronized boolean containsKey(Job key) { return keys.containsKey(key); }
        @Override public synchronized void put(Job key, TileBitmap bitmap) { keys.put(key, Boolean.TRUE); }
        @Override public synchronized void destroy() { keys.clear(); }
        @Override public synchronized void purge() { keys.clear(); }
        @Override public TileBitmap get(Job key) { return null; }
        @Override public TileBitmap getImmediately(Job key) { return null; }
        @Override public int getCapacity() { return 160; }
        @Override public int getCapacityFirstLevel() { return 160; }
        @Override public void setWorkingSet(Set<Job> workingSet) { }
        @Override public void addObserver(Observer observer) { }
        @Override public void removeObserver(Observer observer) { }
    }
}
