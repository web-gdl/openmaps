package com.webgdl.mapa;

import android.app.Application;
import android.content.SharedPreferences;

public final class App extends Application {
    static App self;
    SharedPreferences prefs;
    TileStore tiles;
    LocationSource loc;
    Voice voice;
    NavEngine nav;
    com.webgdl.mapa.search.PlaceStore places;
    com.webgdl.mapa.offline.OfflineMaps offline;

    @Override public void onCreate() {
        super.onCreate();
        self = this;
        Diag.install(this);
        Diag.log("inicio " + BuildInfo.VERSION + " · Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ") · " + android.os.Build.MODEL);
        prefs = getSharedPreferences("mapa", MODE_PRIVATE);
        tiles = new TileStore(this);
        offline = new com.webgdl.mapa.offline.OfflineMaps(this, prefs);
        offline.listener = new com.webgdl.mapa.offline.OfflineMaps.Listener() {
            public void onMapsChanged() {
                new android.os.Handler(getMainLooper()).post(new Runnable() { public void run() { tiles.offlineChanged(); } });
            }
        };
        tiles.setOffline(offline);
        com.webgdl.mapa.offline.MapDownloadService.setMaps(offline);
        // abrir los mapas lee sus encabezados: en segundo plano para no retrasar el arranque
        new Thread(new Runnable() { public void run() {
            try {
                offline.reload();
                for (com.webgdl.mapa.offline.OfflineMaps.Info i : offline.list())
                    Diag.log("mapa sin conexión " + i.name + (i.ok() ? (i.enabled ? " activo" : " desactivado") : ": " + i.error));
            } catch (Throwable t) { Diag.log("mapas sin conexión", t); }
        } }, "abrir-mapas").start();
        places = new com.webgdl.mapa.search.PlaceStore(new java.io.File(getFilesDir(), "lugares.json"), true);
        if (places.lastError() != null) Diag.log(places.lastError());
        if (prefs.contains("guardados") || prefs.contains("recientes")) {
            // datos de la 1.1: se pasan al archivo nuevo y se borran de las preferencias
            places.migrate(unpack(prefs.getString("guardados", "")), unpack(prefs.getString("recientes", "")));
            if (places.lastError() == null) prefs.edit().remove("guardados").remove("recientes").apply();
            Diag.log("lugares migrados: " + places.savedCount() + " guardados, " + places.history().size() + " en historial");
        }
        voice = new Voice(this);
        loc = new LocationSource(this);
        nav = new NavEngine(this);
        loc.addListener(nav);
    }
    private static java.util.List<com.webgdl.mapa.search.Place> unpack(String s) {
        java.util.List<com.webgdl.mapa.search.Place> l = new java.util.ArrayList<>();
        for (String line : s.split("\n")) {
            com.webgdl.mapa.search.Place p = com.webgdl.mapa.search.Place.unpack(line);
            if (p != null) l.add(p);
        }
        return l;
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) tiles.trimMemory();
        else if (level >= TRIM_MEMORY_BACKGROUND) tiles.trimMemory();
    }
    @Override public void onLowMemory() { super.onLowMemory(); tiles.trimMemory(); }
}
