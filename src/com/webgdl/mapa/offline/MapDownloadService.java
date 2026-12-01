package com.webgdl.mapa.offline;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;

import com.webgdl.mapa.net.Http;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Descarga un mapa .map en primer plano, con progreso en la notificación y reanudación: si se corta
 * (o se apaga el auto), al volver a pedirlo continúa donde se quedó gracias al archivo «.part».
 */
public final class MapDownloadService extends Service {
    public interface Listener { void onDownload(Status s); }

    /** Estado visible para la pantalla de ajustes. */
    public static final class Status {
        public final String name, path;
        public final long done, total;
        public final boolean running, finished;
        public final String error;
        Status(String name, String path, long done, long total, boolean running, boolean finished, String error) {
            this.name = name; this.path = path; this.done = done; this.total = total;
            this.running = running; this.finished = finished; this.error = error;
        }
        public int percent() { return total > 0 ? (int) Math.min(100, done * 100 / total) : 0; }
    }

    public static final String EXTRA_PATH = "path", EXTRA_NAME = "name", EXTRA_SIZE = "size", ACTION_CANCEL = "cancelar";
    private static final String CHANNEL = "descargas";
    private static final int NOTE = 2;

    private static volatile Status status;
    private static volatile Listener listener;
    private static volatile OfflineMaps maps;
    private static final Handler main = new Handler(Looper.getMainLooper());

    public static Status status() { return status; }
    /** Error con un mensaje ya pensado para el usuario. */
    static final class Problem extends IOException { Problem(String m) { super(m); } }
    public static void setListener(Listener l) { listener = l; }
    public static void setMaps(OfflineMaps m) { maps = m; }

    public static void start(Context c, String path, String name, long size) {
        Intent i = new Intent(c, MapDownloadService.class).putExtra(EXTRA_PATH, path).putExtra(EXTRA_NAME, name).putExtra(EXTRA_SIZE, size);
        c.startForegroundService(i);
    }
    public static void cancel(Context c) {
        c.startService(new Intent(c, MapDownloadService.class).setAction(ACTION_CANCEL));
    }

    private volatile boolean cancelled;
    private Thread worker;
    private PowerManager.WakeLock wake;
    private long lastNote;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CANCEL.equals(intent.getAction())) {
            cancelled = true;
            if (worker == null) stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTE, note("Preparando la descarga…", 0, 0, true));
        if (worker != null || intent == null) return START_NOT_STICKY;   // una descarga a la vez
        final String path = intent.getStringExtra(EXTRA_PATH);
        final String name = intent.getStringExtra(EXTRA_NAME);
        final long size = intent.getLongExtra(EXTRA_SIZE, -1);
        if (path == null || maps == null) { stopSelf(); return START_NOT_STICKY; }
        cancelled = false;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "openmaps:descarga");
            wake.acquire(6 * 3600 * 1000L);
        }
        worker = new Thread(new Runnable() { public void run() { download(path, name, size); } }, "descarga-mapa");
        worker.start();
        return START_NOT_STICKY;
    }

    private void download(String path, String name, long size) {
        File dir = maps.dir;
        String file = path.substring(path.lastIndexOf('/') + 1);
        File part = new File(dir, file + ".part"), dest = new File(dir, file);
        String error = null;
        long done = part.length(), total = size;
        publish(new Status(name, path, done, total, true, false, null));
        try {
            long free = new StatFs(dir.getPath()).getAvailableBytes();
            if (size > 0 && free < (size - done) + (50L << 20))
                throw new Problem("No hay espacio: hacen falta " + MapCatalog.size(size - done) + " y quedan " + MapCatalog.size(free));
            IOException last = null;
            boolean ok = false;
            for (String base : new String[]{MapCatalog.MIRROR, MapCatalog.INDEX}) {   // espejo primero
                if (cancelled) break;
                try { total = fetch(base + path, part, name, path, size); ok = true; break; }
                catch (Http.StatusException e) { last = e; }
                catch (IOException e) { last = e; if (part.length() > done) break; }   // ya avanzó: no cambiar de servidor
            }
            if (cancelled) throw new Problem("Descarga cancelada");
            if (!ok) throw last != null ? last : new IOException("No se pudo descargar");
            // comprobar que el archivo es un mapa antes de darlo por bueno
            org.mapsforge.map.reader.MapFile mf = new org.mapsforge.map.reader.MapFile(part, "es");
            mf.close();
            dest.delete();
            if (!part.renameTo(dest)) throw new Problem("No se pudo guardar el archivo");
            maps.reload();
        } catch (Throwable t) {
            error = t instanceof Problem ? t.getMessage() : "No se pudo descargar: " + com.webgdl.mapa.Errors.message(t);
            if (t instanceof org.mapsforge.map.reader.header.MapFileException) {
                part.delete();   // descargado pero dañado: no tiene caso reanudarlo
                error = "El archivo descargado está dañado; vuelve a intentarlo";
            }
        }
        final boolean okFinal = error == null;
        publish(new Status(name, path, okFinal ? total : part.length(), total, false, okFinal, error));
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTE + 1, note(okFinal ? name + " listo para usar sin conexión" : error, 0, 0, false));
        main.post(new Runnable() { public void run() {
            worker = null;
            if (wake != null && wake.isHeld()) wake.release();
            stopForeground(true);
            stopSelf();
        } });
    }

    /** Descarga (o continúa) url en part. Devuelve el tamaño total. */
    private long fetch(String url, File part, String name, String path, long expected) throws IOException {
        long have = part.length();
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", Http.UA);
            if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
            int code = c.getResponseCode();
            if (code == 416 && have > 0 && expected > 0 && have >= expected * 0.98) return have;   // ya estaba completo
            if (code != 200 && code != 206) throw new Http.StatusException(code);
            boolean append = code == 206;
            if (!append) have = 0;
            long len = c.getContentLengthLong();
            long total = len > 0 ? have + len : expected;
            InputStream in = c.getInputStream();
            FileOutputStream out = new FileOutputStream(part, append);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                long done = have;
                while ((n = in.read(buf)) > 0) {
                    if (cancelled) throw new Problem("Descarga cancelada");
                    out.write(buf, 0, n);
                    done += n;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastNote > 1000) {
                        lastNote = now;
                        publish(new Status(name, path, done, total, true, false, null));
                        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                        if (nm != null) nm.notify(NOTE, note(name + " · " + MapCatalog.size(done) + " de " + MapCatalog.size(total),
                                total > 0 ? 1000 : 0, total > 0 ? (int) (done * 1000 / total) : 0, true));
                    }
                }
                out.getFD().sync();
                if (total > 0 && done < total) throw new Problem("La descarga se interrumpió; vuelve a pedirla para continuar donde se quedó");
                return done;
            } finally {
                out.close();
                in.close();
            }
        } finally {
            c.disconnect();
        }
    }

    private static void publish(final Status s) {
        status = s;
        main.post(new Runnable() { public void run() { Listener l = listener; if (l != null) l.onDownload(s); } });
    }

    private Notification note(String text, int max, int progress, boolean ongoing) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Descarga de mapas", NotificationManager.IMPORTANCE_LOW));
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(ongoing ? "Descargando mapa sin conexión" : "Mapa sin conexión")
                .setContentText(text)
                .setContentIntent(pi)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true);
        if (ongoing) {
            b.setProgress(max, progress, max == 0);
            PendingIntent cancel = PendingIntent.getService(this, 2, new Intent(this, MapDownloadService.class).setAction(ACTION_CANCEL),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, "Cancelar", cancel).build());
        }
        return b.build();
    }
}
