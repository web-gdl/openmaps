package com.webgdl.mapa;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.webgdl.mapa.route.Navigator;
import com.webgdl.mapa.route.Route;
import com.webgdl.mapa.route.Router;
import com.webgdl.mapa.search.Place;

import java.util.Arrays;

/** Navegación en curso. Vive en la aplicación para seguir guiando aunque la pantalla no esté visible. */
final class NavEngine implements LocationSource.Listener {
    interface Listener {
        void onNavUpdate();
        void onNavRoute(Route r);
        void onNavEnded(boolean arrived);
    }

    private final App app;
    private final Handler main = new Handler(Looper.getMainLooper());
    Listener listener;
    boolean active, rerouting;
    Route route;
    Place dest;
    Navigator navigator;
    Navigator.State state;
    String rerouteError;
    private long lastReroute;
    private int generation;
    private boolean gpsLostSaid;

    NavEngine(App a) { app = a; }

    void start(Route r, Place d) {
        generation++;
        route = r; dest = d;
        navigator = new Navigator(r);
        state = null;
        Diag.log("navegación a " + d.name + " · " + Math.round(r.distance) + " m");
        active = true; rerouting = false; rerouteError = null; gpsLostSaid = false;
        lastReroute = SystemClock.elapsedRealtime();
        app.prefs.edit().putString("nav_dest", d.pack()).putLong("nav_at", System.currentTimeMillis()).apply();
        app.loc.acquire();
        try { app.startForegroundService(new Intent(app, NavService.class)); } catch (RuntimeException ignored) { }
        app.voice.say(Arrays.asList("inicio"));
        main.postDelayed(watchdog, 5000);
        LocationSource.Fix f = app.loc.last;
        if (f != null && app.loc.age() < 5000) onFix(f);
    }

    void stop(boolean arrived) {
        if (!active) return;
        generation++;
        active = false; rerouting = false;
        main.removeCallbacks(watchdog);
        app.prefs.edit().remove("nav_dest").apply();
        app.loc.release();
        try { app.stopService(new Intent(app, NavService.class)); } catch (RuntimeException ignored) { }
        if (!arrived) app.voice.silence();
        if (listener != null) listener.onNavEnded(arrived);
    }

    @Override public void onFix(LocationSource.Fix f) {
        if (!active) return;
        gpsLostSaid = false;
        Navigator.State s = navigator.update(f.lat, f.lon, f.accuracy, f.speed);
        state = s;
        if (s.speak != null) app.voice.say(s.speak);
        if (s.arrived) { if (listener != null) listener.onNavUpdate(); stop(true); return; }
        if (s.offRoute) reroute(f);
        if (listener != null) listener.onNavUpdate();
    }

    private void reroute(LocationSource.Fix f) {
        long now = SystemClock.elapsedRealtime();
        if (rerouting || now - lastReroute < 10000) return;
        rerouting = true;
        lastReroute = now;
        final int gen = generation;
        final double la = f.lat, lo = f.lon;
        final Place d = dest;
        if (rerouteError == null) app.voice.say(Arrays.asList("recalc"));
        new Thread(new Runnable() { public void run() {
            Route r = null; Throwable err = null;
            try { r = Router.route(la, lo, d.lat, d.lon); } catch (Throwable t) { err = t; }
            final Route fr = r; final Throwable fe = err;
            main.post(new Runnable() { public void run() {
                if (gen != generation || !active) return;
                rerouting = false;
                lastReroute = SystemClock.elapsedRealtime();
                if (fr != null) {
                    rerouteError = null;
                    route = fr;
                    navigator = new Navigator(fr);
                    state = null;
                    if (listener != null) listener.onNavRoute(fr);
                    LocationSource.Fix last = app.loc.last;
                    if (last != null) onFix(last);
                } else {
                    rerouteError = Errors.message(fe);
                    Diag.log("recálculo", fe);
                    if (listener != null) listener.onNavUpdate();
                }
            } });
        } }, "recalcular").start();
    }

    /** Avisa una vez si el GPS deja de dar datos durante la navegación. */
    private final Runnable watchdog = new Runnable() { public void run() {
        if (!active) return;
        if (app.loc.age() > 20000 && !gpsLostSaid && state != null) {
            gpsLostSaid = true;
            app.voice.say(Arrays.asList("sin_gps"));
            if (listener != null) listener.onNavUpdate();
        }
        app.loc.ensure();
        main.postDelayed(this, 5000);
    } };
}
