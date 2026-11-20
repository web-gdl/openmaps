package com.webgdl.mapa;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;

/**
 * GPS del estéreo. Todas las llamadas a LocationManager van en un hilo propio: en el 8227L el
 * servicio de ubicación a veces se cuelga y no debe arrastrar la pantalla.
 */
final class LocationSource {
    static final class Fix {
        double lat, lon;
        float accuracy, speed, bearing;
        boolean hasBearing, gps;
        long at;   // SystemClock.elapsedRealtime()
    }
    interface Listener { void onFix(Fix f); }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private HandlerThread thread;
    private Handler bg;
    private int users;
    private volatile boolean running;
    private long lastGpsAt;
    volatile Fix last;
    volatile boolean gpsOff;

    LocationSource(Context c) { ctx = c; }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    boolean hasPermission() {
        return ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    /** Edad del último dato en ms, o un valor enorme si no hay. */
    long age() { Fix f = last; return f == null ? Long.MAX_VALUE : SystemClock.elapsedRealtime() - f.at; }

    /** Cada pantalla o servicio que necesita ubicación llama acquire/release. */
    void acquire() { users++; ensure(); }
    void release() { users = Math.max(0, users - 1); if (users == 0) stop(); }
    /** Vuelve a intentar (p. ej. al conceder el permiso). */
    void ensure() {
        if (running || users == 0 || !hasPermission()) return;
        running = true;
        if (thread == null) {
            thread = new HandlerThread("gps");
            thread.start();
            bg = new Handler(thread.getLooper());
        }
        bg.post(new Runnable() { public void run() { startOnThread(); } });
    }
    private void stop() {
        if (!running) return;
        running = false;
        bg.post(new Runnable() { public void run() {
            try { ((LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE)).removeUpdates(listener); }
            catch (Throwable ignored) { }
        } });
    }

    @SuppressWarnings("MissingPermission")
    private void startOnThread() {
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            Looper looper = thread.getLooper();
            java.util.List<String> all = lm.getAllProviders();
            boolean any = false;
            if (all.contains(LocationManager.GPS_PROVIDER)) {
                gpsOff = !lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, listener, looper);
                any = true;
                if (last == null) deliver(lm.getLastKnownLocation(LocationManager.GPS_PROVIDER), true, false);
            }
            if (all.contains(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 0, listener, looper);
                any = true;
                if (last == null) deliver(lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER), false, false);
            }
            if (!any) gpsOff = true;
            Diag.log("GPS pedido · proveedores " + all + (gpsOff ? " · GPS apagado" : ""));
        } catch (Throwable t) {
            Diag.log("GPS", t);
            running = false;   // permiso revocado o servicio caído: se reintenta en el próximo ensure()
        }
    }

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            deliver(l, LocationManager.GPS_PROVIDER.equals(l.getProvider()), true);
        }
        @Override public void onStatusChanged(String p, int s, Bundle b) { }
        @Override public void onProviderEnabled(String p) { if (LocationManager.GPS_PROVIDER.equals(p)) gpsOff = false; }
        @Override public void onProviderDisabled(String p) { if (LocationManager.GPS_PROVIDER.equals(p)) gpsOff = true; }
    };

    /** live: dato recién recibido; si no, es la última posición conocida y conserva su antigüedad real. */
    private void deliver(Location l, boolean gps, boolean live) {
        if (l == null) return;
        long now = SystemClock.elapsedRealtime();
        if (gps && live) lastGpsAt = now;
        else if (!gps && now - lastGpsAt < 10000) return;   // con GPS reciente, se ignora la red
        double la = l.getLatitude(), lo = l.getLongitude();
        if (Double.isNaN(la) || Double.isNaN(lo) || (la == 0 && lo == 0) || Math.abs(la) > 90) return;
        final Fix f = new Fix();
        f.lat = la; f.lon = lo;
        f.accuracy = l.hasAccuracy() ? l.getAccuracy() : 30;
        f.speed = l.hasSpeed() ? l.getSpeed() : 0;
        f.hasBearing = l.hasBearing() && f.speed > 1.2f;
        f.bearing = l.getBearing();
        f.gps = gps;
        long stamp = l.getElapsedRealtimeNanos() / 1000000L;
        f.at = live || stamp <= 0 || stamp > now ? (live ? now : now - 600000) : stamp;
        main.post(new Runnable() { public void run() {
            last = f;
            for (int i = 0; i < listeners.size(); i++) listeners.get(i).onFix(f);
        } });
    }
}
