package com.webgdl.mapa;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.webgdl.mapa.geo.Geo;
import com.webgdl.mapa.route.Instructions;
import com.webgdl.mapa.route.Navigator;
import com.webgdl.mapa.route.Route;
import com.webgdl.mapa.route.Router;
import com.webgdl.mapa.search.Geocoder;
import com.webgdl.mapa.search.Place;
import com.webgdl.mapa.search.PlaceStore;
import com.webgdl.mapa.offline.MapCatalog;
import com.webgdl.mapa.offline.MapDownloadService;
import com.webgdl.mapa.offline.OfflineMaps;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity implements MapView.Listener, LocationSource.Listener, NavEngine.Listener {
    private static final int BROWSE = 0, PLACE = 1, ROUTE = 2, NAV = 3;
    private static final int[] TURN_ICONS = {
            R.drawable.ic_straight, R.drawable.ic_turn_left, R.drawable.ic_turn_right, R.drawable.ic_turn_slight_left,
            R.drawable.ic_turn_slight_right, R.drawable.ic_turn_sharp_left, R.drawable.ic_turn_sharp_right,
            R.drawable.ic_u_turn_left, R.drawable.ic_merge, R.drawable.ic_ramp_left, R.drawable.ic_ramp_right,
            R.drawable.ic_fork_left, R.drawable.ic_fork_right, R.drawable.ic_roundabout_right, R.drawable.ic_flag,
            R.drawable.ic_navigation};

    private App app;
    private Ui ui;
    private final Handler handler = new Handler();
    private FrameLayout root;
    private MapView map;
    private LinearLayout searchCard, listCard, placeCard, routeCard, navTop, navBottom, fabs;
    private EditText searchBox;
    private ImageView clearBtn, locFab, navIcon, voiceBtn, saveBtn;
    private ListView list;
    private Ui.RowAdapter listAdapter;
    private TextView routeBtn, banner, placeTitle, placeSub, routeTitle, routeSub, navDist, navText, navTime, navInfo, listEmpty;

    private int mode = BROWSE;
    private boolean following, started, askedResume;
    private Place selected;
    private Route preview;
    private Place pendingRoute;
    private boolean pendingStart;
    private int searchGen, routeGen, reverseGen;
    private long lastTouch;
    private double lastBearing;
    private int navZoom = 17;
    private String shownTileError;
    private long savedFixAt;
    private int zoomShift;
    private boolean resuming;
    private final double[] ahead = new double[2];

    // ------------------------------------------------------------------ ciclo de vida
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.self;
        ui = new Ui(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        build();
        setContentView(root);
        double lat = Double.longBitsToDouble(app.prefs.getLong("lat", Double.doubleToLongBits(23.6)));
        double lon = Double.longBitsToDouble(app.prefs.getLong("lon", Double.doubleToLongBits(-102.5)));
        map.setCenter(lat, lon, app.prefs.getFloat("zoom", 5f));
        applySettings();
        if (!app.loc.hasPermission()) requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        if (app.nav.active) enterNav();
        else if (b == null) handleIntent(getIntent());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handleIntent(i); }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        app.loc.addListener(this);
        app.loc.acquire();
        app.nav.listener = this;
        applySettings();
        LocationSource.Fix f = app.loc.last;
        if (f != null) showFix(f, 0);
        if (app.nav.active) { if (mode != NAV) enterNav(); else onNavUpdate(); }
        else if (mode == NAV) leaveNav();
        handler.postDelayed(ticker, 6000);
        if (!askedResume && !app.nav.active && mode == BROWSE) { askedResume = true; offerResume(); }
    }
    @Override protected void onStop() {
        super.onStop();
        started = false;
        handler.removeCallbacks(ticker);
        app.loc.removeListener(this);
        app.loc.release();
        if (app.nav.listener == this) app.nav.listener = null;
        app.prefs.edit().putLong("lat", Double.doubleToLongBits(map.centerLat()))
                .putLong("lon", Double.doubleToLongBits(map.centerLon()))
                .putFloat("zoom", (float) (mode == NAV ? 15 : map.zoom())).apply();
    }
    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (code == REQ_STORAGE) {
            if (r.length > 0 && r[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) scanForMaps();
            else say("Sin permiso de almacenamiento no se pueden buscar mapas en la memoria USB o SD", 6000);
            return;
        }
        app.loc.ensure();
        if (!app.loc.hasPermission()) say("Sin permiso de ubicación no se puede mostrar tu posición ni navegar", 6000);
    }
    private final Runnable ticker = new Runnable() { public void run() {
        applyNight();
        if (mode == NAV) {
            onNavUpdate();
            if (!following && SystemClock.uptimeMillis() - lastTouch > 12000) setFollowing(true);
        } else if (app.loc.gpsOff && app.loc.hasPermission()) say("El GPS está apagado: actívalo en los ajustes del estéreo", 5000);
        else {
            String e = app.tiles.recentError();
            // dentro de un mapa sin conexión no hace falta avisar que no se descargan mapas
            if (app.offline.at(map.centerLat(), map.centerLon()) != null) e = null;
            if (e != null && !e.equals(shownTileError)) say("No se pueden descargar mapas: " + e
                    + (app.offline.active() ? "" : ". Para usar el mapa sin internet: Ajustes ▸ Mapas sin conexión"), 7000);
            shownTileError = e;
        }
        handler.postDelayed(this, mode == NAV ? 4000 : 6000);
    } };

    @Override public void onBackPressed() {
        if (listCard.getVisibility() == View.VISIBLE) { hideList(); return; }
        if (mode == NAV) { confirmExit(); return; }
        if (mode == ROUTE) { cancelRoute(); return; }
        if (mode == PLACE) { closePlace(); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ interfaz
    private void build() {
        root = new FrameLayout(this);
        root.setFocusableInTouchMode(true);   // para que la búsqueda no tome el foco al abrir
        map = new MapView(this, app.tiles);
        map.listener = this;
        root.addView(map, new FrameLayout.LayoutParams(-1, -1));
        int m = ui.dp(12);
        int sw = getResources().getDisplayMetrics().widthPixels;
        boolean narrow = sw < ui.dp(700);   // teléfono en vertical: tarjetas a todo el ancho
        int cardW = narrow ? sw - 2 * m : ui.dp(440);

        // --- búsqueda
        searchCard = ui.card(LinearLayout.HORIZONTAL, Ui.CARD);
        searchCard.setGravity(Gravity.CENTER_VERTICAL);
        searchCard.addView(ui.icon(R.drawable.ic_search, 14, new View.OnClickListener() { public void onClick(View v) { submitSearch(); } }), Ui.lp(ui.dp(60), ui.dp(60), 0));
        searchBox = new EditText(this);
        searchBox.setHint("Buscar lugares");
        searchBox.setHintTextColor(Ui.SUB);
        searchBox.setTextColor(Ui.TEXT);
        searchBox.setTextSize(20);
        searchBox.setSingleLine(true);
        searchBox.setBackground(null);
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        searchBox.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int id, KeyEvent e) {
                if (id == EditorInfo.IME_ACTION_SEARCH || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_DOWN)) { submitSearch(); return true; }
                return false;
            }
        });
        searchBox.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b2, int d) { }
            public void onTextChanged(CharSequence c, int a, int b2, int d) { }
            public void afterTextChanged(android.text.Editable e) { updateClear(); if (!settingText) onTyping(); }
        });
        searchBox.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (searchBox.length() == 0) showSaved(); } });
        searchBox.setOnFocusChangeListener(new View.OnFocusChangeListener() { public void onFocusChange(View v, boolean f) { if (f && searchBox.length() == 0) showSaved(); } });
        searchCard.addView(searchBox, Ui.lp(0, ui.dp(60), 1));
        clearBtn = ui.icon(R.drawable.ic_close, 16, new View.OnClickListener() { public void onClick(View v) { handler.removeCallbacks(suggestRun); searchGen++; setSearchText(""); hideList(); if (mode == PLACE) closePlace(); } });
        searchCard.addView(clearBtn, Ui.lp(ui.dp(56), ui.dp(60), 0));
        clearBtn.setVisibility(View.GONE);
        searchCard.addView(ui.icon(R.drawable.ic_bookmarks, 15, new View.OnClickListener() { public void onClick(View v) { showMyPlaces(false); } }), Ui.lp(ui.dp(56), ui.dp(60), 0));
        searchCard.addView(ui.icon(R.drawable.ic_settings, 15, new View.OnClickListener() { public void onClick(View v) { showSettings(); } }), Ui.lp(ui.dp(56), ui.dp(60), 0));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(cardW, ui.dp(60), Gravity.TOP | Gravity.LEFT);
        p.setMargins(m, m, m, m);
        root.addView(searchCard, p);

        // --- lista de resultados / guardados
        listCard = ui.card(LinearLayout.VERTICAL, Ui.CARD);
        listEmpty = ui.label("", 18, Ui.SUB, false);
        listEmpty.setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18));
        listCard.addView(listEmpty);
        list = new ListView(this);
        listAdapter = ui.new RowAdapter();
        list.setAdapter(listAdapter);
        list.setDividerHeight(0);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                Object t = listAdapter.rows.get(i).tag;
                if ("mis".equals(t)) { hideList(); showMyPlaces(false); return; }
                Place p = placeOf(t);
                if (p != null) {
                    handler.removeCallbacks(suggestRun);
                    searchGen++;
                    hideList(); hideKeyboard();
                    setSearchText(p.name);
                    selectPlace(p, true);
                }
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> a, View v, int i, long id) {
                Object t = listAdapter.rows.get(i).tag;
                if (!(t instanceof PlaceStore.Saved) && !(t instanceof PlaceStore.Visit)) return false;
                placeOptions(t, new Runnable() { public void run() { showSaved(); } }, null);
                return true;
            }
        });
        listCard.addView(list, Ui.lp(-1, -2, 0));
        p = new FrameLayout.LayoutParams(cardW, -2, Gravity.TOP | Gravity.LEFT);
        p.setMargins(m, m + ui.dp(68), m, m);
        root.addView(listCard, p);
        listCard.setVisibility(View.GONE);

        // --- tarjeta de lugar
        placeCard = ui.card(LinearLayout.VERTICAL, Ui.CARD);
        placeCard.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        placeTitle = ui.label("", 22, Ui.TEXT, true);
        placeTitle.setMaxLines(2);
        placeSub = ui.label("", 16, Ui.SUB, false);
        placeSub.setMaxLines(2);
        placeSub.setPadding(0, ui.dp(4), 0, ui.dp(12));
        placeCard.addView(placeTitle);
        placeCard.addView(placeSub);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        routeBtn = ui.button("Cómo llegar", Ui.BLUE, new View.OnClickListener() { public void onClick(View v) { if (selected != null) requestRoute(selected, false); } });
        row.addView(routeBtn, Ui.lp(0, ui.dp(58), 1));
        saveBtn = ui.icon(R.drawable.ic_star_border, 13, new View.OnClickListener() { public void onClick(View v) { toggleSaved(); } });
        row.addView(saveBtn, Ui.lp(ui.dp(60), ui.dp(58), 0));
        row.addView(ui.icon(R.drawable.ic_close, 14, new View.OnClickListener() { public void onClick(View v) { closePlace(); } }), Ui.lp(ui.dp(60), ui.dp(58), 0));
        placeCard.addView(row);
        p = new FrameLayout.LayoutParams(cardW, -2, Gravity.BOTTOM | Gravity.LEFT);
        p.setMargins(m, m, m, m);
        root.addView(placeCard, p);
        placeCard.setVisibility(View.GONE);

        // --- vista previa de la ruta
        routeCard = ui.card(LinearLayout.VERTICAL, Ui.CARD);
        routeCard.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        routeTitle = ui.label("", 26, Ui.TEXT, true);
        routeSub = ui.oneLine(ui.label("", 16, Ui.SUB, false));
        routeSub.setPadding(0, ui.dp(4), 0, ui.dp(12));
        routeCard.addView(routeTitle);
        routeCard.addView(routeSub);
        row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(ui.button("Iniciar", Ui.GREEN, new View.OnClickListener() { public void onClick(View v) { startNav(); } }), Ui.lp(0, ui.dp(58), 1));
        row.addView(ui.icon(R.drawable.ic_list, 14, new View.OnClickListener() { public void onClick(View v) { showSteps(preview, 0); } }), Ui.lp(ui.dp(60), ui.dp(58), 0));
        row.addView(ui.icon(R.drawable.ic_close, 14, new View.OnClickListener() { public void onClick(View v) { cancelRoute(); } }), Ui.lp(ui.dp(60), ui.dp(58), 0));
        routeCard.addView(row);
        p = new FrameLayout.LayoutParams(cardW, -2, Gravity.BOTTOM | Gravity.LEFT);
        p.setMargins(m, m, m, m);
        root.addView(routeCard, p);
        routeCard.setVisibility(View.GONE);

        // --- navegación: próxima maniobra
        navTop = ui.card(LinearLayout.HORIZONTAL, Ui.GREEN);
        navTop.setGravity(Gravity.CENTER_VERTICAL);
        navTop.setPadding(ui.dp(10), ui.dp(10), ui.dp(14), ui.dp(10));
        navIcon = ui.icon(R.drawable.ic_straight, 4, null);
        navTop.addView(navIcon, Ui.lp(ui.dp(92), ui.dp(92), 0));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(ui.dp(10), 0, 0, 0);
        navDist = ui.label("", 40, Ui.TEXT, true);
        navText = ui.label("", 20, Ui.TEXT, false);
        navText.setMaxLines(2);
        navText.setPadding(0, ui.dp(4), 0, 0);
        col.addView(navDist);
        col.addView(navText);
        navTop.addView(col, Ui.lp(0, -2, 1));
        navTop.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            Navigator.State s = app.nav.state;
            showSteps(app.nav.route, s == null ? 0 : Math.max(0, s.step));
        } });
        p = new FrameLayout.LayoutParams(cardW, -2, Gravity.TOP | Gravity.LEFT);
        p.setMargins(m, m, m, m);
        root.addView(navTop, p);
        navTop.setVisibility(View.GONE);

        // --- navegación: tiempo restante y controles
        navBottom = ui.card(LinearLayout.HORIZONTAL, Ui.CARD);
        navBottom.setGravity(Gravity.CENTER_VERTICAL);
        navBottom.setPadding(ui.dp(16), ui.dp(8), ui.dp(6), ui.dp(8));
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        navTime = ui.oneLine(ui.label("", 28, Ui.TEXT, true));
        navInfo = ui.oneLine(ui.label("", 16, Ui.SUB, false));
        navInfo.setPadding(0, ui.dp(3), 0, 0);
        col.addView(navTime);
        col.addView(navInfo);
        navBottom.addView(col, Ui.lp(0, -2, 1));
        voiceBtn = ui.icon(R.drawable.ic_volume_up, 13, new View.OnClickListener() { public void onClick(View v) {
            app.voice.setEnabled(!app.voice.enabled());
            applySettings();
            say(app.voice.enabled() ? "Voz activada" : "Voz silenciada", 2000);
        } });
        navBottom.addView(voiceBtn, Ui.lp(ui.dp(60), ui.dp(60), 0));
        ImageView exit = ui.icon(R.drawable.ic_close, 13, new View.OnClickListener() { public void onClick(View v) { confirmExit(); } });
        exit.setBackground(ui.ripple(Ui.RED, 30));
        LinearLayout.LayoutParams lp = Ui.lp(ui.dp(60), ui.dp(60), 0);
        lp.leftMargin = ui.dp(4);
        navBottom.addView(exit, lp);
        p = new FrameLayout.LayoutParams(cardW, -2, Gravity.BOTTOM | Gravity.LEFT);
        p.setMargins(m, m, m, m);
        root.addView(navBottom, p);
        navBottom.setVisibility(View.GONE);

        // --- botones del mapa
        fabs = new LinearLayout(this);
        fabs.setOrientation(LinearLayout.VERTICAL);
        fabs.setClipChildren(false); fabs.setClipToPadding(false);
        fabs.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        int fs = ui.dp(66);
        LinearLayout.LayoutParams fl = Ui.lp(fs, fs, 0);
        fabs.addView(ui.fab(R.drawable.ic_add, new View.OnClickListener() { public void onClick(View v) { map.zoomBy(1); userMoved(); } }), fl);
        fl = Ui.lp(fs, fs, 0); fl.topMargin = ui.dp(10);
        fabs.addView(ui.fab(R.drawable.ic_remove, new View.OnClickListener() { public void onClick(View v) { map.zoomBy(-1); userMoved(); } }), fl);
        fl = Ui.lp(fs, fs, 0); fl.topMargin = ui.dp(10);
        locFab = ui.fab(R.drawable.ic_my_location, new View.OnClickListener() { public void onClick(View v) { centerOnMe(); } });
        fabs.addView(locFab, fl);
        p = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        p.setMargins(0, 0, ui.dp(6), 0);
        root.addView(fabs, p);

        // --- avisos
        banner = ui.label("", 18, Ui.TEXT, false);
        banner.setBackground(ui.round(0xF2000000, 12));
        banner.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        banner.setMaxLines(3);
        banner.setElevation(8 * ui.d);
        banner.setMaxWidth(narrow ? sw - 2 * m : sw - cardW - 3 * m);
        p = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        p.setMargins(m, narrow ? m + ui.dp(150) : m, m, m);
        root.addView(banner, p);
        banner.setVisibility(View.GONE);
        root.requestFocus();
    }

    private void say(String msg, long ms) {
        banner.setText(msg);
        banner.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideBanner);
        if (ms > 0) handler.postDelayed(hideBanner, ms);
    }
    private final Runnable hideBanner = new Runnable() { public void run() { banner.setVisibility(View.GONE); } };

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
        searchBox.clearFocus();
    }

    private void applySettings() {
        float density = getResources().getDisplayMetrics().density;
        int sc = app.prefs.getInt("nitidez", 0);
        // 0: teselas a su resolución real (nítido, más calles y nombres); 1 y 2: ampliadas (letra más grande, menos nítido)
        map.setTileScale((sc == 0 ? 1f : sc == 2 ? 2f : 1.5f) * Math.max(1f, density * 0.62f));
        zoomShift = sc == 0 ? 1 : 0;   // en nítido se usa un nivel más para ver el mismo terreno
        voiceBtn.setImageResource(app.voice.enabled() ? R.drawable.ic_volume_up : R.drawable.ic_volume_off);
        applyNight();
    }
    private void applyNight() {
        int t = app.prefs.getInt("tema", 0);
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean night = t == 2 || (t == 0 && (h >= 19 || h < 7));
        map.setStyle(TileStore.OSM, night, night);
    }
    private void show(int newMode) {
        mode = newMode;
        if (mode != ROUTE && mode != NAV) resuming = false;
        updateClear();
        searchCard.setVisibility(mode == NAV ? View.GONE : View.VISIBLE);
        placeCard.setVisibility(mode == PLACE ? View.VISIBLE : View.GONE);
        routeCard.setVisibility(mode == ROUTE ? View.VISIBLE : View.GONE);
        navTop.setVisibility(mode == NAV ? View.VISIBLE : View.GONE);
        navBottom.setVisibility(mode == NAV ? View.VISIBLE : View.GONE);
        if (mode != BROWSE) listCard.setVisibility(View.GONE);
        int w = root.getWidth(), h = root.getHeight();
        if (mode == NAV && w > h && w > 0) {
            float left = ui.dp(452), right = ui.dp(84);
            map.setAnchor((left + (w - left - right) / 2f) / w, 0.68f);
        } else map.setAnchor(0.5f, mode == NAV ? 0.62f : 0.5f);
    }

    // ------------------------------------------------------------------ mapa y ubicación
    @Override public void onMapTouched() { userMoved(); if (listCard.getVisibility() == View.VISIBLE) hideList(); if (searchBox.hasFocus()) hideKeyboard(); }
    private void userMoved() {
        lastTouch = SystemClock.uptimeMillis();
        if (following) setFollowing(false);
    }
    private void setFollowing(boolean f) {
        following = f;
        locFab.setColorFilter(f ? Ui.ACCENT : 0xFFFFFFFF);
        if (f && mode == NAV) onNavUpdate();
    }
    @Override public void onMapLongPress(double lat, double lon) {
        if (mode == NAV) return;
        final Place p = new Place("Punto marcado", String.format(Locale.US, "%.5f, %.5f", lat, lon), lat, lon);
        selectPlace(p, false);
        final int gen = ++reverseGen;
        new Thread(new Runnable() { public void run() {
            Place r = null;
            try { r = Geocoder.reverse(p.lat, p.lon); } catch (Throwable ignored) { }
            final Place fr = r;
            handler.post(new Runnable() { public void run() {
                if (fr != null && gen == reverseGen && selected == p && mode == PLACE) { selected = fr; fillPlace(); }
            } });
        } }, "direccion").start();
    }
    private void centerOnMe() {
        LocationSource.Fix f = app.loc.last;
        if (!app.loc.hasPermission()) { requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1); return; }
        app.loc.ensure();
        if (f == null) { say(app.loc.gpsOff ? "El GPS está apagado: actívalo en los ajustes del estéreo" : "Buscando señal de GPS…", 4000); setFollowing(true); return; }
        setFollowing(true);
        if (mode != NAV) map.animateTo(f.lat, f.lon, Math.max(15 + zoomShift, map.targetZoom()), 0, 400);
    }
    @Override public void onFix(LocationSource.Fix f) {
        if (!started) return;
        if (app.nav.active) return;   // la navegación actualiza la pantalla por su cuenta
        showFix(f, 900);
        if (pendingRoute != null) { Place p = pendingRoute; pendingRoute = null; requestRoute(p, pendingStart); }
    }
    private void showFix(LocationSource.Fix f, long anim) {
        if (f.hasBearing) lastBearing = f.bearing;
        if (f.at - savedFixAt > 30000 || savedFixAt == 0) {
            savedFixAt = f.at;
            app.prefs.edit().putLong("gps_lat", Double.doubleToLongBits(f.lat)).putLong("gps_lon", Double.doubleToLongBits(f.lon)).apply();
        }
        if (app.nav.active) return;
        map.setLocation(f.lat, f.lon, f.accuracy, lastBearing, false, anim);
        if (!app.prefs.contains("lat") && !following && mode == BROWSE && map.zoom() < 8) {
            // primera vez: ir a donde está el auto
            app.prefs.edit().putLong("lat", Double.doubleToLongBits(f.lat)).apply();
            map.setCenter(f.lat, f.lon, 15 + zoomShift);
            setFollowing(true);
        } else if (following && mode != NAV) map.animateTo(f.lat, f.lon, map.targetZoom(), 0, Math.max(anim, 1));
    }

    // ------------------------------------------------------------------ búsqueda y lugares
    private boolean listShowsSaved, settingText;

    /** Punto de referencia para ordenar resultados: el auto, salvo que el mapa esté mirando a otra zona. */
    private double[] bias() {
        LocationSource.Fix f = app.loc.last;
        double la = map.centerLat(), lo = map.centerLon();
        if (f != null && Geo.dist(f.lat, f.lon, la, lo) < 60000) { la = f.lat; lo = f.lon; }
        return new double[]{la, lo};
    }
    private void setSearchText(String t) {
        settingText = true;
        searchBox.setText(t);
        searchBox.setSelection(searchBox.length());
        settingText = false;
    }
    private Ui.Row row(Place p, int icon) {
        double[] b = bias();
        return new Ui.Row(icon, p.name, p.detail, Geo.formatDist(Geo.dist(b[0], b[1], p.lat, p.lon)), p);
    }
    /** Guardados e historial que coinciden con lo escrito (sin distinguir acentos). */
    private List<Ui.Row> localMatches(String q) {
        List<Ui.Row> rows = new ArrayList<>();
        String[] words = Geocoder.fold(q).split("\\s+");
        List<Object> all = new ArrayList<Object>(app.places.saved());
        all.addAll(app.places.history());
        for (Object o : all) {
            Place p = placeOf(o);
            if (o instanceof PlaceStore.Visit && app.places.find(p.lat, p.lon) != null) continue;
            String hay = Geocoder.fold(p.name + " " + p.detail);
            boolean ok = true;
            for (String w : words) if (!hay.contains(w)) { ok = false; break; }
            if (ok && rows.size() < 4) rows.add(entryRow(o));
        }
        return rows;
    }
    private void onTyping() {
        if (mode == NAV || mode == ROUTE) return;
        handler.removeCallbacks(suggestRun);
        searchGen++;
        String q = searchBox.getText().toString().trim();
        if (q.isEmpty()) { showSaved(); return; }
        List<Ui.Row> local = localMatches(q);
        if (!local.isEmpty() || q.length() < 3) showRows(local, null, false);
        if (q.length() >= 3) handler.postDelayed(suggestRun, 450);
    }
    private final Runnable suggestRun = new Runnable() { public void run() {
        final String q = searchBox.getText().toString().trim();
        if (q.length() < 3 || mode == NAV || mode == ROUTE) return;
        final int gen = ++searchGen;
        final double[] b = bias();
        new Thread(new Runnable() { public void run() {
            List<Place> res = null;
            try { res = Geocoder.suggest(q, b[0], b[1]); } catch (Throwable t) { Diag.log("sugerencias", t); }
            final List<Place> fr = res;
            handler.post(new Runnable() { public void run() {
                if (fr == null || gen != searchGen || isFinishing() || mode == NAV || mode == ROUTE) return;
                if (!q.equals(searchBox.getText().toString().trim())) return;
                List<Ui.Row> rows = localMatches(q);
                for (Place p : fr) {
                    boolean dup = false;
                    for (Ui.Row r : rows) if (((Place) r.tag).same(p)) dup = true;
                    if (!dup) rows.add(row(p, R.drawable.ic_place));
                }
                showRows(rows, rows.isEmpty() ? "Sin sugerencias. Pulsa la lupa para buscar a fondo." : null, false);
            } });
        } }, "sugerir").start();
    } };
    private void hideList() { listCard.setVisibility(View.GONE); }
    private void showRows(List<Ui.Row> rows, String empty, boolean saved) {
        listShowsSaved = saved;
        listAdapter.rows.clear();
        listAdapter.rows.addAll(rows);
        listAdapter.notifyDataSetChanged();
        listEmpty.setText(empty == null ? "" : empty);
        listEmpty.setVisibility(rows.isEmpty() && empty != null ? View.VISIBLE : View.GONE);
        list.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
        int max = root.getHeight() - ui.dp(68 + 36);
        ViewGroup.LayoutParams lp = list.getLayoutParams();
        lp.height = Math.max(ui.dp(66), Math.min(rows.size() * ui.dp(70), max));
        list.setLayoutParams(lp);
        list.setSelection(0);
        if (mode == PLACE) closePlace();
        if (mode == BROWSE) listCard.setVisibility(rows.isEmpty() && empty == null ? View.GONE : View.VISIBLE);
    }
    // ------------------------------------------------------------------ mis lugares
    private static Place placeOf(Object o) {
        if (o instanceof Place) return (Place) o;
        if (o instanceof PlaceStore.Saved) return ((PlaceStore.Saved) o).place;
        if (o instanceof PlaceStore.Visit) return ((PlaceStore.Visit) o).place;
        return null;
    }
    private static int kindIcon(int kind) {
        return kind == PlaceStore.HOME ? R.drawable.ic_home : kind == PlaceStore.WORK ? R.drawable.ic_work : R.drawable.ic_star;
    }
    private static String kindLabel(int kind) { return kind == PlaceStore.HOME ? "Casa" : kind == PlaceStore.WORK ? "Trabajo" : ""; }
    /** Fila para un guardado o un destino del historial. */
    private Ui.Row entryRow(Object o) {
        double[] b = bias();
        Place p = placeOf(o);
        String dist = Geo.formatDist(Geo.dist(b[0], b[1], p.lat, p.lon));
        if (o instanceof PlaceStore.Saved) {
            PlaceStore.Saved s = (PlaceStore.Saved) o;
            String k = kindLabel(s.kind);
            String sub = k.isEmpty() ? p.detail : p.detail.isEmpty() ? k : k + " · " + p.detail;
            return new Ui.Row(kindIcon(s.kind), p.name, sub, dist, o);
        }
        if (o instanceof PlaceStore.Visit) {
            PlaceStore.Visit v = (PlaceStore.Visit) o;
            String sub = PlaceStore.when(v.last, System.currentTimeMillis()) + (v.count > 1 ? " · " + v.count + " veces" : "")
                    + (p.detail.isEmpty() ? "" : " · " + p.detail);
            return new Ui.Row(R.drawable.ic_history, p.name, sub, dist, o);
        }
        return new Ui.Row(R.drawable.ic_place, p.name, p.detail, dist, o);
    }
    /** El lugar con su nombre guardado, si lo tiene. */
    private Place named(Place p) {
        PlaceStore.Saved s = app.places.find(p.lat, p.lon);
        return s == null ? p : s.place;
    }
    private boolean historyOn() { return app.prefs.getBoolean("historial", true); }

    /** Al tocar la búsqueda vacía: Casa, Trabajo, guardados y los destinos recientes. */
    private void showSaved() {
        if (mode != BROWSE && mode != PLACE) return;
        List<Ui.Row> rows = new ArrayList<>();
        for (PlaceStore.Saved sv : app.places.saved()) { if (rows.size() >= 8) break; rows.add(entryRow(sv)); }
        int recent = 0;
        for (PlaceStore.Visit v : app.places.history()) {
            if (recent >= 6) break;
            if (app.places.find(v.place.lat, v.place.lon) != null) continue;
            rows.add(entryRow(v)); recent++;
        }
        if (rows.isEmpty()) { hideList(); return; }
        rows.add(new Ui.Row(R.drawable.ic_bookmarks, "Ver todos mis lugares", "Mantén presionado un lugar para editarlo", null, "mis"));
        if (mode == PLACE) closePlace();
        showRows(rows, null, true);
    }

    /** Pantalla «Mis lugares»: pestañas Guardados e Historial. */
    private void showMyPlaces(boolean history) {
        hideKeyboard();
        hideList();
        final boolean[] tab = {history};
        final AlertDialog[] dlg = new AlertDialog[1];
        final Ui.RowAdapter ad = ui.new RowAdapter();
        final ListView lv = new ListView(this);
        lv.setAdapter(ad);
        lv.setDividerHeight(0);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));
        final TextView tSaved = ui.button("Guardados", Ui.GRAY, null), tHist = ui.button("Historial", Ui.GRAY, null);
        LinearLayout.LayoutParams lp = Ui.lp(0, ui.dp(54), 1);
        lp.rightMargin = ui.dp(8);
        tabs.addView(tSaved, lp);
        tabs.addView(tHist, Ui.lp(0, ui.dp(54), 1));
        box.addView(tabs);
        box.addView(lv, Ui.lp(-1, -2, 0));
        final Runnable fill = new Runnable() { public void run() {
            tSaved.setBackground(ui.ripple(tab[0] ? Ui.GRAY : Ui.BLUE, 12));
            tHist.setBackground(ui.ripple(tab[0] ? Ui.BLUE : Ui.GRAY, 12));
            ad.rows.clear();
            if (!tab[0]) {
                ad.rows.add(new Ui.Row(R.drawable.ic_add_location_alt, "Guardar mi ubicación actual", "Para volver aquí después", null, "aqui"));
                for (PlaceStore.Saved sv : app.places.saved()) ad.rows.add(entryRow(sv));
                if (app.places.savedCount() == 0)
                    ad.rows.add(new Ui.Row(0, "Aún no tienes lugares guardados", "Busca un lugar o mantén presionado el mapa y toca la estrella", null, null));
                else if (app.places.ofKind(PlaceStore.HOME) == null)
                    ad.rows.add(new Ui.Row(0, "Consejo: marca tu Casa", "Mantén presionado un lugar ▸ Editar ▸ Casa", null, null));
            } else {
                if (!historyOn()) ad.rows.add(new Ui.Row(R.drawable.ic_history, "El historial está desactivado", "Toca para activarlo", null, "activar"));
                List<PlaceStore.Visit> h = app.places.history();
                for (PlaceStore.Visit v : h) ad.rows.add(entryRow(v));
                if (h.isEmpty()) ad.rows.add(new Ui.Row(0, "Aún no hay destinos", "Cada vez que inicias una navegación, el destino se anota aquí", null, null));
                else ad.rows.add(new Ui.Row(R.drawable.ic_delete, "Borrar todo el historial", null, null, "borrar"));
            }
            ad.notifyDataSetChanged();
            lv.setSelection(0);
        } };
        tSaved.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { tab[0] = false; fill.run(); } });
        tHist.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { tab[0] = true; fill.run(); } });
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                Object t = ad.rows.get(i).tag;
                if ("aqui".equals(t)) saveCurrentLocation(fill);
                else if ("activar".equals(t)) { app.prefs.edit().putBoolean("historial", true).apply(); fill.run(); }
                else if ("borrar".equals(t)) confirmClearHistory(fill);
                else if (placeOf(t) != null) { dlg[0].dismiss(); selectPlace(placeOf(t), true); }
            }
        });
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> a, View v, int i, long id) {
                Object t = ad.rows.get(i).tag;
                if (!(t instanceof PlaceStore.Saved) && !(t instanceof PlaceStore.Visit)) return false;
                placeOptions(t, fill, dlg[0]);
                return true;
            }
        });
        fill.run();
        dlg[0] = new AlertDialog.Builder(this).setTitle("Mis lugares").setView(box).setPositiveButton("Cerrar", null).show();
    }

    /** Menú de un guardado o de un destino del historial. */
    private void placeOptions(final Object entry, final Runnable refresh, final AlertDialog parent) {
        final Place p = placeOf(entry);
        final PlaceStore.Saved saved = entry instanceof PlaceStore.Saved ? (PlaceStore.Saved) entry : app.places.find(p.lat, p.lon);
        final List<Ui.Row> rows = new ArrayList<>();
        rows.add(new Ui.Row(R.drawable.ic_navigation, "Ir ahora", null, null, "ir"));
        rows.add(new Ui.Row(R.drawable.ic_place, "Ver en el mapa", null, null, "ver"));
        if (saved != null) rows.add(new Ui.Row(R.drawable.ic_edit, "Cambiar nombre o tipo", "Lugar, Casa o Trabajo", null, "editar"));
        else rows.add(new Ui.Row(R.drawable.ic_star_border, "Guardar en mis lugares", null, null, "guardar"));
        if (entry instanceof PlaceStore.Saved) rows.add(new Ui.Row(R.drawable.ic_delete, "Quitar de guardados", null, null, "quitar"));
        else rows.add(new Ui.Row(R.drawable.ic_delete, "Quitar del historial", null, null, "olvidar"));
        pick(p.name, rows, new Pick() { public void on(Object k) {
            if ("ir".equals(k) || "ver".equals(k)) {
                if (parent != null) parent.dismiss();
                hideList();
                selectPlace(p, true);
                if ("ir".equals(k)) requestRoute(p, true);
            } else if ("editar".equals(k)) editSaved(saved.place, saved, refresh);
            else if ("guardar".equals(k)) editSaved(p, null, refresh);
            else if ("quitar".equals(k)) { app.places.remove((PlaceStore.Saved) entry); refresh.run(); refreshPlaceCard(); say("Quitado de guardados", 2000); }
            else if ("olvidar".equals(k)) { app.places.remove((PlaceStore.Visit) entry); refresh.run(); }
        } });
    }

    interface Pick { void on(Object tag); }
    /** Lista de opciones con filas grandes, cómodas de tocar en el auto. */
    private void pick(String title, List<Ui.Row> rows, final Pick cb) {
        final Ui.RowAdapter ad = ui.new RowAdapter();
        ad.rows.addAll(rows);
        ListView lv = new ListView(this);
        lv.setAdapter(ad);
        lv.setDividerHeight(0);
        final AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(lv).setNegativeButton("Cancelar", null).show();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) { d.dismiss(); cb.on(ad.rows.get(i).tag); }
        });
    }

    /** Guardar un lugar o editar uno guardado: nombre y tipo (Lugar, Casa, Trabajo). */
    private android.widget.EditText editSaved(final Place p, final PlaceStore.Saved existing, final Runnable after) {
        return editSaved(p, existing, after, new Place[]{p});
    }
    private android.widget.EditText editSaved(final Place p, final PlaceStore.Saved existing, final Runnable after, final Place[] base) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(22), ui.dp(8), ui.dp(22), 0);
        final EditText name = new EditText(this);
        name.setText(p.name);
        name.setSelectAllOnFocus(true);
        name.setTextSize(20);
        name.setSingleLine(true);
        name.setHint("Nombre");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_ACTION_DONE);
        box.addView(name);
        TextView where = ui.label(p.detail.isEmpty() ? String.format(Locale.US, "%.5f, %.5f", p.lat, p.lon) : p.detail, 15, Ui.SUB, false);
        where.setMaxLines(2);
        where.setPadding(ui.dp(4), ui.dp(6), 0, ui.dp(10));
        box.addView(where);
        final android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        rg.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"Lugar", "Casa", "Trabajo"};
        for (int k = 0; k < 3; k++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(labels[k]);
            rb.setTextSize(19);
            rb.setTextColor(Ui.TEXT);
            rb.setId(100 + k);
            rb.setMinHeight(ui.dp(54));
            rb.setPadding(0, 0, ui.dp(18), 0);
            rg.addView(rb);
        }
        rg.check(100 + (existing == null ? PlaceStore.PLACE : existing.kind));
        box.addView(rg);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(existing == null ? "Guardar lugar" : "Editar lugar").setView(box)
                .setPositiveButton("Guardar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    String n = name.getText().toString().trim();
                    Place src = base[0];
                    if (n.isEmpty()) n = src.name;
                    int kind = Math.max(0, rg.getCheckedRadioButtonId() - 100);
                    if (existing != null && !existing.place.same(src)) app.places.remove(existing);
                    app.places.save(new Place(n, src.detail, src.lat, src.lon), kind);
                    if (app.places.lastError() != null) Diag.log("lugares: " + app.places.lastError());
                    after.run();
                    refreshPlaceCard();
                    say(kind == PlaceStore.HOME ? "Guardado como Casa" : kind == PlaceStore.WORK ? "Guardado como Trabajo" : "Guardado en Mis lugares", 2500);
                } })
                .setNegativeButton("Cancelar", null);
        if (existing != null) b.setNeutralButton("Quitar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
            app.places.remove(existing);
            after.run();
            refreshPlaceCard();
            say("Quitado de guardados", 2000);
        } });
        b.show();
        return name;
    }

    /** Guarda dónde está el auto ahora; el nombre se completa con la dirección si llega a tiempo. */
    private void saveCurrentLocation(final Runnable after) {
        LocationSource.Fix f = app.loc.last;
        double la, lo;
        if (f != null) { la = f.lat; lo = f.lon; }
        else if (app.prefs.contains("gps_lat")) {
            la = Double.longBitsToDouble(app.prefs.getLong("gps_lat", 0));
            lo = Double.longBitsToDouble(app.prefs.getLong("gps_lon", 0));
        } else { say("Todavía no hay ubicación del GPS", 4000); return; }
        if (f == null || app.loc.age() > 120000) say("Se usará la última ubicación conocida", 4000);
        Calendar c = Calendar.getInstance();
        final String initial = "Ubicación del " + PlaceStore.when(c.getTimeInMillis(), c.getTimeInMillis() + 86400000L * 400).replaceAll(" \\d{4}$", "")
                + String.format(Locale.US, " %d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        final Place p = new Place(initial, String.format(Locale.US, "%.5f, %.5f", la, lo), la, lo);
        final Place[] base = {p};
        final EditText name = editSaved(p, null, after, base);
        final double fla = la, flo = lo;
        new Thread(new Runnable() { public void run() {
            Place r = null;
            try { r = Geocoder.reverse(fla, flo); } catch (Throwable t) { Diag.log("dirección", t); }
            final Place fr = r;
            handler.post(new Runnable() { public void run() {
                if (fr == null) return;
                base[0] = new Place(fr.name, fr.detail, fla, flo);
                if (name.getText().toString().equals(initial)) name.setText(fr.name);
            } });
        } }, "direccion").start();
    }

    private void confirmClearHistory(final Runnable after) {
        new AlertDialog.Builder(this).setMessage("¿Borrar todos los destinos del historial? Tus lugares guardados no se tocan.")
                .setPositiveButton("Borrar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    app.places.clearHistory();
                    if (after != null) after.run();
                    say("Historial borrado", 2000);
                } }).setNegativeButton("Cancelar", null).show();
    }
    private void refreshPlaceCard() { if (mode == PLACE && selected != null) fillPlace(); }
    private void updateClear() {
        clearBtn.setVisibility(searchBox.length() > 0 || mode == PLACE ? View.VISIBLE : View.GONE);
    }

    private void submitSearch() {
        final String q = searchBox.getText().toString().trim();
        handler.removeCallbacks(suggestRun);
        hideKeyboard();
        if (mode == ROUTE) cancelRoute();
        if (q.isEmpty()) { showSaved(); return; }
        Place direct = Geocoder.parseCoords(q);
        if (direct != null) { hideList(); selectPlace(direct, true); return; }
        final int gen = ++searchGen;
        showRows(new ArrayList<Ui.Row>(), "Buscando «" + q + "»…", false);
        final double la = bias()[0], lo = bias()[1];
        new Thread(new Runnable() { public void run() {
            List<Place> res = null; Throwable err = null;
            try { res = Geocoder.search(q, la, lo); } catch (Throwable t) { err = t; Diag.log("búsqueda «" + q + "»", t); }
            final List<Place> fr = res; final Throwable fe = err;
            handler.post(new Runnable() { public void run() {
                if (gen != searchGen || isFinishing() || mode == NAV || mode == ROUTE) return;
                if (fr == null) { showRows(new ArrayList<Ui.Row>(), Errors.message(fe) + offlineHint(fe), false); return; }
                List<Ui.Row> rows = new ArrayList<>();
                for (Place p : fr) rows.add(row(p, R.drawable.ic_place));
                showRows(rows, rows.isEmpty() ? "Sin resultados para «" + q + "»" : null, false);
            } });
        } }, "buscar").start();
    }
    private void selectPlace(Place p, boolean move) {
        if (mode == NAV) return;
        if (mode == ROUTE) cancelRoute();
        selected = p;
        following = false; locFab.setColorFilter(0xFFFFFFFF);
        map.setPin(p.lat, p.lon);
        fillPlace();
        show(PLACE);
        if (move) map.animateTo(p.lat, p.lon, Math.max(16 + zoomShift, Math.min(17 + zoomShift, map.zoom())), 0, 400);
    }
    private void fillPlace() {
        Place p = selected;
        PlaceStore.Saved sv = app.places.find(p.lat, p.lon);
        placeTitle.setText(sv != null ? sv.place.name : p.name);
        LocationSource.Fix f = app.loc.last;
        String d = f == null ? "" : Geo.formatDist(Geo.dist(f.lat, f.lon, p.lat, p.lon)) + " en línea recta";
        placeSub.setText(p.detail.isEmpty() ? d : d.isEmpty() ? p.detail : p.detail + "\n" + d);
        saveBtn.setImageResource(sv == null ? R.drawable.ic_star_border : kindIcon(sv.kind));
        saveBtn.setColorFilter(sv != null ? 0xFFFFD54F : 0xFFFFFFFF);
    }
    private void closePlace() {
        routeGen++; pendingRoute = null;
        routeBtn.setText("Cómo llegar");
        selected = null;
        map.clearPin();
        show(BROWSE);
    }
    private void toggleSaved() {
        if (selected == null) return;
        PlaceStore.Saved sv = app.places.find(selected.lat, selected.lon);
        Runnable none = new Runnable() { public void run() { } };
        if (sv == null) editSaved(selected, null, none);
        else editSaved(sv.place, sv, none);
    }

    // ------------------------------------------------------------------ ruta
    private void requestRoute(final Place to, final boolean autoStart) {
        if (mode == NAV) return;
        // Origen: el GPS si es reciente; si no, la última posición conocida (la ruta se corrige sola al
        // llegar la señal). Solo se espera cuando no se sabe nada de dónde está el auto.
        LocationSource.Fix f = app.loc.last;
        final boolean fresh = f != null && app.loc.age() <= 120000;
        final double la, lo;
        if (f != null) { la = f.lat; lo = f.lon; }
        else if (app.prefs.contains("gps_lat")) {
            la = Double.longBitsToDouble(app.prefs.getLong("gps_lat", 0));
            lo = Double.longBitsToDouble(app.prefs.getLong("gps_lon", 0));
        } else {
            pendingRoute = to; pendingStart = autoStart;
            selected = to;
            Diag.log("ruta en espera: todavía no hay ninguna ubicación" + (app.loc.hasPermission() ? "" : " (sin permiso)"));
            if (!app.loc.hasPermission()) {
                say("Falta el permiso de ubicación para calcular la ruta", 6000);
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
            } else say(app.loc.gpsOff ? "El GPS está apagado: actívalo para calcular la ruta" : "Aún no hay señal de GPS. La ruta se calculará en cuanto llegue.", 0);
            routeBtn.setText("Esperando GPS…");
            app.loc.ensure();
            return;
        }
        pendingRoute = null;
        final int gen = ++routeGen;
        Diag.log(String.format(Locale.US, "ruta: %.5f,%.5f → %.5f,%.5f (%s) · GPS %s", la, lo, to.lat, to.lon, to.name, fresh ? "reciente" : "antiguo"));
        routeBtn.setText("Calculando…");
        say("Calculando la ruta…", 0);
        new Thread(new Runnable() { public void run() {
            Route r = null; Throwable err = null;
            try { r = Router.route(la, lo, to.lat, to.lon); } catch (Throwable t) { err = t; Diag.log("ruta fallida", t); }
            final Route fr = r; final Throwable fe = err;
            handler.post(new Runnable() { public void run() {
                if (gen != routeGen || isFinishing() || mode == NAV) return;
                routeBtn.setText("Cómo llegar");
                if (fr == null) { say(Errors.message(fe) + offlineHint(fe) + ". Toca «Cómo llegar» para reintentar.", 10000); return; }
                Diag.log("ruta lista: " + Math.round(fr.distance) + " m, " + fr.steps.length + " maniobras");
                if (fresh) hideBanner.run();
                else say("Ruta desde tu última ubicación conocida; se ajustará al recibir la señal de GPS", 7000);
                selected = to;
                preview = fr;
                map.clearPin();
                map.setDest(to.lat, to.lon);
                map.setRoute(fr);
                routeTitle.setText(Geo.formatTime(fr.duration) + "  ·  " + Geo.formatDist(fr.distance));
                routeSub.setText("a " + named(to).name);
                show(ROUTE);
                fitRoute(fr);
                if (autoStart) startNav();
            } });
        } }, "ruta").start();
    }
    private void fitRoute(Route r) {
        double a = 90, b = 180, c = -90, d = -180;
        for (int i = 0; i < r.size(); i++) {
            a = Math.min(a, r.lat[i]); c = Math.max(c, r.lat[i]);
            b = Math.min(b, r.lon[i]); d = Math.max(d, r.lon[i]);
        }
        int w = root.getWidth(), h = root.getHeight(), pad = ui.dp(40);
        if (w > h) map.fitBounds(a, b, c, d, ui.dp(452) + pad, pad, ui.dp(84) + pad, pad);
        else map.fitBounds(a, b, c, d, pad, ui.dp(90) + pad, ui.dp(84) + pad, ui.dp(170) + pad);
    }
    private void cancelRoute() {
        routeGen++;
        routeBtn.setText("Cómo llegar");
        preview = null;
        map.setRoute(null);
        map.clearDest();
        if (selected != null) { map.setPin(selected.lat, selected.lon); fillPlace(); show(PLACE); }
        else show(BROWSE);
    }

    // ------------------------------------------------------------------ navegación
    private void startNav() {
        if (preview == null || selected == null) return;
        if (!app.loc.hasPermission()) { say("Falta el permiso de ubicación", 4000); return; }
        app.nav.listener = this;
        Place dest = named(selected);
        // el destino se anota al iniciar (no al reanudar una ruta que ya estaba anotada)
        if (historyOn() && !resuming) app.places.visit(dest, System.currentTimeMillis());
        resuming = false;
        app.nav.start(preview, dest);
        preview = null;
        enterNav();
    }
    private void enterNav() {
        hideKeyboard();
        hideBanner.run();
        Route r = app.nav.route;
        map.clearPin();
        map.setRoute(r);
        if (app.nav.dest != null) map.setDest(app.nav.dest.lat, app.nav.dest.lon);
        show(NAV);
        root.post(new Runnable() { public void run() { if (mode == NAV) { show(NAV); setFollowing(true); } } });
        setFollowing(true);
    }
    private void leaveNav() {
        map.setRoute(null);
        map.clearDest();
        selected = null;
        following = false; locFab.setColorFilter(0xFFFFFFFF);
        show(BROWSE);
        map.rotateTo(0);
        LocationSource.Fix f = app.loc.last;
        if (f != null) showFix(f, 0);
    }
    private void confirmExit() {
        new AlertDialog.Builder(this).setMessage("¿Terminar la navegación?")
                .setPositiveButton("Terminar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { app.nav.stop(false); } })
                .setNegativeButton("Seguir", null).show();
    }
    @Override public void onNavRoute(Route r) {
        map.setRoute(r);
        say("Ruta recalculada", 2500);
    }
    @Override public void onNavEnded(boolean arrived) {
        if (arrived) say("Has llegado a tu destino", 6000);
        leaveNav();
    }
    @Override public void onNavUpdate() {
        NavEngine nav = app.nav;
        if (!nav.active || mode != NAV) return;
        Navigator.State s = nav.state;
        LocationSource.Fix f = app.loc.last;
        long age = app.loc.age();
        if (s == null || f == null) {
            navIcon.setImageResource(R.drawable.ic_navigation);
            navDist.setText("");
            navText.setText(age > 8000 ? "Buscando señal de GPS…" : "Preparando la ruta…");
            navTime.setText(Geo.formatTime(nav.route.duration));
            navInfo.setText(Geo.formatDist(nav.route.distance));
            return;
        }
        double bearing = s.onRoute ? s.bearing : f.hasBearing ? f.bearing : lastBearing;
        double la = s.lat, lo = s.lon;
        int seg = s.segment;
        Route rr = nav.route;
        if (s.onRoute && f.speed > 2 && age < 3000) {
            // La pantalla tarda ~1 s en alcanzar cada dato del GPS: se dibuja donde estará el auto, no donde estaba.
            seg = rr.pointAt(s.along + Math.min(40, f.speed), ahead);
            la = ahead[0]; lo = ahead[1];
            if (rr.cum[seg + 1] - rr.cum[seg] > 2) bearing = Geo.bearing(rr.lat[seg], rr.lon[seg], rr.lat[seg + 1], rr.lon[seg + 1]);
        }
        lastBearing = bearing;
        if (s.onRoute) map.setRouteProgress(seg, la, lo);
        map.setLocation(la, lo, 0, bearing, true, 1000);
        float kmh = f.speed * 3.6f;
        if (following) {
            if (navZoom == 17 && kmh > 52) navZoom = 16; else if (navZoom == 16 && kmh > 92) navZoom = 15;
            else if (navZoom == 15 && kmh < 80) navZoom = 16; else if (navZoom == 16 && kmh < 40) navZoom = 17;
            boolean northUp = app.prefs.getBoolean("norte", false);
            boolean turnSoon = s.onRoute && s.step > 0 && s.distToStep < 220 && kmh < 75;
            map.animateTo(la, lo, (turnSoon ? Math.max(navZoom, 18) : navZoom) + zoomShift, northUp ? 0 : bearing, 1000);
        }
        Route r = nav.route;
        if (age > 20000) {
            navIcon.setImageResource(R.drawable.ic_my_location);
            navDist.setText("Sin GPS");
            navText.setText("Se perdió la señal; se reanuda sola al volver");
        } else if (nav.rerouting || s.offRoute) {
            navIcon.setImageResource(R.drawable.ic_directions);
            navDist.setText("");
            navText.setText(nav.rerouteError != null ? "Fuera de la ruta. " + nav.rerouteError : "Recalculando la ruta…");
        } else if (s.step >= 0 && s.step < r.steps.length) {
            Route.Step st = r.steps[s.step];
            navIcon.setImageResource(TURN_ICONS[Instructions.icon(st)]);
            navDist.setText(Geo.formatDist(s.distToStep));
            navText.setText(Instructions.text(st));
        }
        navTime.setText(Geo.formatTime(s.remainingTime));
        String eta = new SimpleDateFormat("H:mm", Locale.US).format(new Date(System.currentTimeMillis() + (long) (s.remainingTime * 1000)));
        navInfo.setText(Geo.formatDist(s.remaining) + "  ·  llegada " + eta + "  ·  " + Math.round(kmh) + " km/h");
    }

    private void showSteps(Route r, int from) {
        if (r == null) return;
        Ui.RowAdapter ad = ui.new RowAdapter();
        for (int i = Math.max(0, from); i < r.steps.length; i++) {
            Route.Step s = r.steps[i];
            ad.rows.add(new Ui.Row(TURN_ICONS[Instructions.icon(s)], Instructions.text(s), null,
                    i == r.steps.length - 1 ? "" : Geo.formatDist(s.distance), null));
        }
        ListView lv = new ListView(this);
        lv.setAdapter(ad);
        lv.setDividerHeight(0);
        new AlertDialog.Builder(this).setTitle("Indicaciones").setView(lv).setPositiveButton("Cerrar", null).show();
    }

    private void offerResume() {
        final Place p = Place.unpack(app.prefs.getString("nav_dest", null));
        long at = app.prefs.getLong("nav_at", 0);
        if (p == null) return;
        app.prefs.edit().remove("nav_dest").apply();
        if (System.currentTimeMillis() - at > 12L * 3600 * 1000 || System.currentTimeMillis() < at) return;
        new AlertDialog.Builder(this).setTitle("Ruta sin terminar").setMessage("¿Continuar hacia «" + p.name + "»?")
                .setPositiveButton("Continuar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { resuming = true; requestRoute(p, true); } })
                .setNegativeButton("No", null).show();
    }

    // ------------------------------------------------------------------ enlaces de otras apps
    private void handleIntent(Intent i) {
        if (i == null || !Intent.ACTION_VIEW.equals(i.getAction())) return;
        Uri u = i.getData();
        if (u == null || app.nav.active) return;
        askedResume = true;
        Place p = Geocoder.parseUri(u.toString());
        if (p == null) return;
        if ("?".equals(p.detail)) {
            setSearchText(p.name);
            root.post(new Runnable() { public void run() { submitSearch(); } });
        } else {
            selectPlace(p, true);
            if ("google.navigation".equals(u.getScheme())) requestRoute(p, false);
        }
    }

    // ------------------------------------------------------------------ ajustes
    private void showSettings() {
        hideKeyboard();
        final Ui.RowAdapter ad = ui.new RowAdapter();
        final ListView lv = new ListView(this);
        lv.setAdapter(ad);
        lv.setDividerHeight(0);
        final Runnable fill = new Runnable() { public void run() {
            ad.rows.clear();
            int tema = app.prefs.getInt("tema", 0), esc = app.prefs.getInt("nitidez", 0);
            ad.rows.add(new Ui.Row(app.voice.enabled() ? R.drawable.ic_volume_up : R.drawable.ic_volume_off, "Avisos de voz", app.voice.enabled() ? "Activados" : "Silenciados", null, "voz"));
            ad.rows.add(new Ui.Row(R.drawable.ic_volume_up, "Probar la voz", "Reproduce un aviso de ejemplo", null, "probar"));
            ad.rows.add(new Ui.Row(R.drawable.ic_explore, "Colores del mapa", tema == 0 ? "Automático (noche de 19:00 a 7:00)" : tema == 1 ? "Día" : "Noche", null, "tema"));
            ad.rows.add(new Ui.Row(R.drawable.ic_search, "Detalle del mapa", esc == 0 ? "Nítido: más calles y nombres" : esc == 1 ? "Letra grande (menos nítido)" : "Letra muy grande (menos nítido)", null, "escala"));
            ad.rows.add(new Ui.Row(R.drawable.ic_north, "Vista al navegar", app.prefs.getBoolean("norte", false) ? "Norte arriba" : "Rumbo arriba", null, "norte"));
            int nOff = 0;
            for (OfflineMaps.Info i : app.offline.list()) if (i.enabled && i.ok()) nOff++;
            MapDownloadService.Status ds = MapDownloadService.status();
            ad.rows.add(new Ui.Row(R.drawable.ic_map, "Mapas sin conexión", ds != null && ds.running ? "Descargando " + ds.name + " · " + ds.percent() + " %"
                    : nOff == 0 ? "Ninguno: el mapa necesita internet" : nOff + (nOff == 1 ? " mapa activo" : " mapas activos"), null, "offline"));
            ad.rows.add(new Ui.Row(R.drawable.ic_delete, "Mapas guardados en el equipo", String.format(Locale.US, "%.1f MB · toca para borrar", app.tiles.diskBytes() / 1048576.0), null, "cache"));
            ad.rows.add(new Ui.Row(R.drawable.ic_bookmarks, "Mis lugares", app.places.savedCount() + " guardados · " + app.places.history().size() + " destinos en el historial", null, "mis"));
            ad.rows.add(new Ui.Row(R.drawable.ic_history, "Historial de destinos", historyOn() ? "Se anota cada destino al iniciar la navegación" : "Desactivado: no se anotan destinos", null, "hist"));
            ad.rows.add(new Ui.Row(R.drawable.ic_delete, "Borrar historial de destinos", "Los lugares guardados no se tocan", null, "borrarhist"));
            ad.rows.add(new Ui.Row(R.drawable.ic_list, "Diagnóstico", "GPS, conexión y últimos errores", null, "diag"));
            ad.rows.add(new Ui.Row(R.drawable.ic_place, "Acerca de", "Open Maps " + BuildInfo.VERSION, null, "acerca"));
            ad.notifyDataSetChanged();
        } };
        fill.run();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                String k = (String) ad.rows.get(i).tag;
                if (k.equals("voz")) app.voice.setEnabled(!app.voice.enabled());
                else if (k.equals("probar")) app.voice.say(Arrays.asList("en_500", "der"), true);
                else if (k.equals("tema")) app.prefs.edit().putInt("tema", (app.prefs.getInt("tema", 0) + 1) % 3).apply();
                else if (k.equals("escala")) app.prefs.edit().putInt("nitidez", (app.prefs.getInt("nitidez", 0) + 1) % 3).apply();
                else if (k.equals("norte")) { app.prefs.edit().putBoolean("norte", !app.prefs.getBoolean("norte", false)).apply(); if (mode == NAV) onNavUpdate(); }
                else if (k.equals("cache")) app.tiles.clearDisk(fill);
                else if (k.equals("offline")) showOfflineMaps();
                else if (k.equals("acerca")) showAbout();
                else if (k.equals("diag")) showDiag();
                else if (k.equals("mis")) showMyPlaces(false);
                else if (k.equals("hist")) app.prefs.edit().putBoolean("historial", !historyOn()).apply();
                else if (k.equals("borrarhist")) confirmClearHistory(fill);

                applySettings();
                fill.run();
            }
        });
        settingsDialog = new AlertDialog.Builder(this).setTitle("Ajustes").setView(lv).setPositiveButton("Cerrar", null).show();
    }
    // ------------------------------------------------------------------ mapas sin conexión
    private static final int REQ_STORAGE = 2, REQ_PICK_MAP = 7;
    private Runnable offlineRefresh;
    private AlertDialog settingsDialog;

    private String offlineHint(Throwable t) {
        boolean net = t instanceof java.io.IOException && !(t instanceof com.webgdl.mapa.net.Http.StatusException)
                && !(t instanceof Route.NoRouteException);
        return net && app.offline.active() ? " (sin internet solo funciona el mapa; buscar y calcular rutas necesitan conexión)" : "";
    }
    private void offlineChanged() { if (offlineRefresh != null) offlineRefresh.run(); }
    private void inBackground(final Runnable work, final Runnable then) {
        new Thread(new Runnable() { public void run() {
            try { work.run(); } catch (Throwable t) { Diag.log("mapas sin conexión", t); }
            handler.post(new Runnable() { public void run() { if (then != null) then.run(); offlineChanged(); } });
        } }, "mapas").start();
    }
    private static String mapDate(long ms) {
        if (ms <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        String[] m = {"ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic"};
        return c.get(Calendar.DAY_OF_MONTH) + " " + m[c.get(Calendar.MONTH)] + " " + c.get(Calendar.YEAR);
    }
    private String freeSpace() {
        try { return MapCatalog.size(new android.os.StatFs(app.offline.dir.getPath()).getAvailableBytes()); }
        catch (RuntimeException e) { return "?"; }
    }

    /** Ajustes ▸ Mapas sin conexión: lista de mapas, descarga y archivos de USB o SD. */
    private void showOfflineMaps() {
        final Ui.RowAdapter ad = ui.new RowAdapter();
        final ListView lv = new ListView(this);
        lv.setAdapter(ad);
        lv.setDividerHeight(0);
        final AlertDialog[] dlg = new AlertDialog[1];
        final Runnable fill = new Runnable() { public void run() {
            ad.rows.clear();
            MapDownloadService.Status ds = MapDownloadService.status();
            if (ds != null && ds.running)
                ad.rows.add(new Ui.Row(R.drawable.ic_download, "Descargando " + ds.name + " · " + ds.percent() + " %",
                        MapCatalog.size(ds.done) + (ds.total > 0 ? " de " + MapCatalog.size(ds.total) : "") + " · toca para cancelar", null, "cancelar"));
            else if (ds != null && ds.error != null)
                ad.rows.add(new Ui.Row(R.drawable.ic_download, ds.name + ": no se completó", ds.error + " · toca para reintentar", null, "reintentar"));
            for (OfflineMaps.Info i : app.offline.list()) {
                String sub;
                if (!i.ok()) sub = "No se puede abrir: " + i.error;
                else sub = (i.enabled ? "Activo" : "Desactivado") + " · " + MapCatalog.size(i.bytes)
                        + (i.date > 0 ? " · datos del " + mapDate(i.date) : "") + (i.downloaded ? "" : " · archivo externo");
                ad.rows.add(new Ui.Row(i.downloaded ? R.drawable.ic_map : R.drawable.ic_sd_card, i.name, sub, null, i));
            }
            if (app.offline.list().isEmpty())
                ad.rows.add(new Ui.Row(0, "Todavía no hay mapas sin conexión", "Con uno instalado, el mapa se ve sin internet en toda su zona", null, null));
            ad.rows.add(new Ui.Row(R.drawable.ic_download, "Descargar un mapa…", "Por país o región · conviene usar Wi-Fi · libre: " + freeSpace(), null, "descargar"));
            ad.rows.add(new Ui.Row(R.drawable.ic_folder_open, "Elegir un archivo .map…", "Copiado a una memoria USB o SD", null, "elegir"));
            ad.rows.add(new Ui.Row(R.drawable.ic_search, "Buscar mapas en el equipo y en USB", null, null, "buscar"));
            ad.notifyDataSetChanged();
        } };
        offlineRefresh = fill;
        fill.run();
        final Runnable tick = new Runnable() { public void run() {
            if (dlg[0] == null || !dlg[0].isShowing()) return;
            MapDownloadService.Status ds = MapDownloadService.status();
            if (ds != null && ds.running) fill.run();
            handler.postDelayed(this, 1000);
        } };
        MapDownloadService.setListener(new MapDownloadService.Listener() {
            public void onDownload(MapDownloadService.Status st) {
                if (!st.running) { fill.run(); if (st.finished) say(st.name + " ya funciona sin conexión", 5000); }
            }
        });
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                Object t = ad.rows.get(i).tag;
                if (t instanceof OfflineMaps.Info) offlineMapOptions((OfflineMaps.Info) t, dlg[0]);
                else if ("descargar".equals(t)) browseCatalog("", fill);
                else if ("elegir".equals(t)) pickMapFile();
                else if ("buscar".equals(t)) scanForMaps();
                else if ("cancelar".equals(t)) {
                    MapDownloadService.cancel(MainActivity.this);
                    say("Cancelando… lo descargado se conserva para continuar después", 4000);
                } else if ("reintentar".equals(t)) {
                    MapDownloadService.Status ds = MapDownloadService.status();
                    if (ds != null) MapDownloadService.start(MainActivity.this, ds.path, ds.name, ds.total);
                    handler.postDelayed(fill, 500);
                }
            }
        });
        dlg[0] = new AlertDialog.Builder(this).setTitle("Mapas sin conexión").setView(lv).setPositiveButton("Cerrar", null).show();
        dlg[0].setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface d) { offlineRefresh = null; MapDownloadService.setListener(null); }
        });
        handler.postDelayed(tick, 1000);
    }

    private void offlineMapOptions(final OfflineMaps.Info info, final AlertDialog parent) {
        List<Ui.Row> rows = new ArrayList<>();
        if (info.ok()) {
            rows.add(new Ui.Row(R.drawable.ic_place, "Ver su zona en el mapa", null, null, "ver"));
            rows.add(new Ui.Row(R.drawable.ic_map, info.enabled ? "Desactivar" : "Activar",
                    info.enabled ? "Se usará el mapa en línea en su zona" : "Usarlo en su zona", null, "activar"));
        }
        rows.add(new Ui.Row(R.drawable.ic_delete, info.downloaded ? "Borrar del equipo" : "Quitar de la lista",
                info.downloaded ? "Libera " + MapCatalog.size(info.bytes) : "El archivo de la memoria no se toca", null, "quitar"));
        pick(info.name, rows, new Pick() { public void on(Object k) {
            if ("ver".equals(k)) {
                if (parent != null) parent.dismiss();
                if (settingsDialog != null) settingsDialog.dismiss();
                int pad = ui.dp(40);
                map.fitBounds(info.minLat, info.minLon, info.maxLat, info.maxLon, pad, pad + ui.dp(70), ui.dp(84) + pad, pad);
                userMoved();
            } else if ("activar".equals(k)) {
                inBackground(new Runnable() { public void run() { app.offline.setEnabled(info.id, !info.enabled); } }, null);
            } else if ("quitar".equals(k)) {
                if (!info.downloaded) { inBackground(new Runnable() { public void run() { app.offline.remove(info); } }, null); return; }
                new AlertDialog.Builder(MainActivity.this).setMessage("¿Borrar «" + info.name + "» (" + MapCatalog.size(info.bytes) + ")? Para volver a usarlo habrá que descargarlo otra vez.")
                        .setPositiveButton("Borrar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                            inBackground(new Runnable() { public void run() { app.offline.remove(info); } }, null);
                        } }).setNegativeButton("Cancelar", null).show();
            }
        } });
    }

    /** Navega el catálogo de Mapsforge por carpetas (continente → país) y descarga el mapa elegido. */
    private void browseCatalog(final String path, final Runnable after) {
        final Ui.RowAdapter ad = ui.new RowAdapter();
        final ListView lv = new ListView(this);
        lv.setAdapter(ad);
        lv.setDividerHeight(0);
        ad.rows.add(new Ui.Row(R.drawable.ic_download, "Cargando la lista de mapas…", null, null, null));
        final AlertDialog d = new AlertDialog.Builder(this).setTitle(path.isEmpty() ? "Descargar un mapa" : MapCatalog.pretty(path.replaceAll("/$", "").replaceAll(".*/", "")))
                .setView(lv).setNegativeButton("Cerrar", null).show();
        new Thread(new Runnable() { public void run() {
            List<MapCatalog.Entry> res = null; Throwable err = null;
            try { res = MapCatalog.parse(com.webgdl.mapa.net.Http.getText(MapCatalog.INDEX + path, 1 << 20, 15000), path); }
            catch (Throwable t) { err = t; Diag.log("catálogo de mapas", t); }
            final List<MapCatalog.Entry> fr = res; final Throwable fe = err;
            handler.post(new Runnable() { public void run() {
                ad.rows.clear();
                if (!path.isEmpty()) ad.rows.add(new Ui.Row(R.drawable.ic_arrow_back, "Volver", null, null, "volver"));
                if (fr == null) ad.rows.add(new Ui.Row(0, "No se pudo cargar la lista", Errors.message(fe), null, null));
                else for (MapCatalog.Entry e : fr) {
                    if (e.folder) ad.rows.add(new Ui.Row(R.drawable.ic_folder_open, e.label(), null, null, e));
                    else ad.rows.add(new Ui.Row(R.drawable.ic_map, e.label(), e.date.isEmpty() ? null : "Datos del " + e.date, MapCatalog.size(e.bytes), e));
                }
                ad.notifyDataSetChanged();
            } });
        } }, "catalogo").start();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                Object t = ad.rows.get(i).tag;
                if ("volver".equals(t)) {
                    d.dismiss();
                    String up = path.replaceAll("[^/]+/$", "");
                    browseCatalog(up, after);
                } else if (t instanceof MapCatalog.Entry) {
                    final MapCatalog.Entry e = (MapCatalog.Entry) t;
                    if (e.folder) { d.dismiss(); browseCatalog(e.path, after); return; }
                    confirmDownload(e, d, after);
                }
            }
        });
    }

    private void confirmDownload(final MapCatalog.Entry e, final AlertDialog catalog, final Runnable after) {
        MapDownloadService.Status ds = MapDownloadService.status();
        if (ds != null && ds.running) { say("Ya hay una descarga en curso: " + ds.name, 4000); return; }
        long free = -1;
        try { free = new android.os.StatFs(app.offline.dir.getPath()).getAvailableBytes(); } catch (RuntimeException ignored) { }
        String msg = "Tamaño: " + (e.bytes > 0 ? MapCatalog.size(e.bytes) : "desconocido") + "\nEspacio libre: " + (free >= 0 ? MapCatalog.size(free) : "?")
                + "\n\nConviene usar Wi-Fi. La descarga sigue aunque cierres la app y, si se corta, continúa donde se quedó al pedirla de nuevo."
                + "\n\nCon el mapa instalado podrás ver el mapa sin internet en su zona; buscar y calcular rutas seguirán necesitando conexión.";
        if (e.bytes > 0 && free >= 0 && free < e.bytes + (50L << 20)) msg = "No hay espacio suficiente.\n\n" + msg;
        new AlertDialog.Builder(this).setTitle("Descargar " + e.label()).setMessage(msg)
                .setPositiveButton("Descargar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    MapDownloadService.start(MainActivity.this, e.path, e.label(), e.bytes);
                    catalog.dismiss();
                    say("Descargando " + e.label() + "; el avance se ve en la notificación", 5000);
                    handler.postDelayed(after, 600);
                } }).setNegativeButton("Cancelar", null).show();
    }

    /** Selector de archivos del sistema; si el estéreo no lo trae, se buscan los mapas a mano. */
    private void pickMapFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_PICK_MAP); }
        catch (android.content.ActivityNotFoundException e) {
            say("Este equipo no tiene selector de archivos; se buscarán los mapas en la memoria", 5000);
            scanForMaps();
        }
    }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_PICK_MAP || result != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (RuntimeException e) { Diag.log("permiso del archivo", e); }
        inBackground(new Runnable() { public void run() { app.offline.addExternal(u.toString()); } }, new Runnable() { public void run() {
            for (OfflineMaps.Info i : app.offline.list()) if (i.id.equals(u.toString()))
                say(i.ok() ? i.name + " agregado: ya funciona sin conexión" : "No se pudo usar el archivo: " + i.error, 6000);
        } });
    }

    /** Busca archivos .map en la memoria del equipo, tarjetas SD y memorias USB. */
    private void scanForMaps() {
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        say("Buscando mapas en la memoria y en USB…", 0);
        final List<java.io.File> found = new ArrayList<>();
        inBackground(new Runnable() { public void run() {
            java.util.Set<String> seen = new java.util.HashSet<>();
            List<java.io.File> roots = new ArrayList<>();
            roots.add(android.os.Environment.getExternalStorageDirectory());
            for (String base : new String[]{"/storage", "/mnt", "/mnt/media_rw", "/mnt/usb"}) {
                java.io.File[] l = new java.io.File(base).listFiles();
                if (l != null) for (java.io.File f : l) if (f.isDirectory() && !f.getName().equals("self") && !f.getName().equals("emulated")) roots.add(f);
            }
            for (java.io.File r : roots) scan(r, 0, found, seen);
        } }, new Runnable() { public void run() {
            hideBanner.run();
            if (found.isEmpty()) { say("No se encontraron archivos .map. Cópialo a la memoria USB o SD y vuelve a buscar.", 7000); return; }
            final List<Ui.Row> rows = new ArrayList<>();
            for (java.io.File f : found) rows.add(new Ui.Row(R.drawable.ic_sd_card, MapCatalog.pretty(f.getName()), f.getParent(), MapCatalog.size(f.length()), f));
            pick("Mapas encontrados", rows, new Pick() { public void on(Object t) {
                final java.io.File f = (java.io.File) t;
                inBackground(new Runnable() { public void run() { app.offline.addExternal("file:" + f.getAbsolutePath()); } }, new Runnable() { public void run() {
                    for (OfflineMaps.Info i : app.offline.list()) if (i.id.equals("file:" + f.getAbsolutePath()))
                        say(i.ok() ? i.name + " agregado: ya funciona sin conexión" : "No se pudo usar el archivo: " + i.error, 6000);
                } });
            } });
        } });
    }
    private void scan(java.io.File d, int depth, List<java.io.File> out, java.util.Set<String> seen) {
        if (depth > 4 || out.size() > 40) return;
        String canon;
        try { canon = d.getCanonicalPath(); } catch (java.io.IOException e) { return; }
        if (!seen.add(canon) || canon.startsWith(app.offline.dir.getPath())) return;
        java.io.File[] l = d.listFiles();
        if (l == null) return;
        for (java.io.File f : l) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) { if (!(depth == 0 && n.equals("Android"))) scan(f, depth + 1, out, seen); }
            else if (n.toLowerCase(Locale.ROOT).endsWith(".map") && f.length() > (1 << 20)) out.add(f);
        }
    }

    private void showDiag() {
        LocationSource.Fix f = app.loc.last;
        StringBuilder b = new StringBuilder();
        b.append("Open Maps ").append(BuildInfo.VERSION).append(" · Android ").append(android.os.Build.VERSION.RELEASE).append(" · ").append(android.os.Build.MODEL).append('\n');
        b.append("Permiso de ubicación: ").append(app.loc.hasPermission() ? "sí" : "NO").append(app.loc.gpsOff ? " · GPS APAGADO" : "").append('\n');
        if (f == null) b.append("GPS: sin datos todavía\n");
        else b.append(String.format(Locale.US, "GPS: %.5f, %.5f · ±%.0f m · %.0f km/h · hace %d s%s\n", f.lat, f.lon, f.accuracy, f.speed * 3.6f, app.loc.age() / 1000, f.gps ? "" : " (red)"));
        b.append(String.format(Locale.US, "Mapa: zoom %.1f · caché %.1f MB\n", map.zoom(), app.tiles.diskBytes() / 1048576.0));
        b.append("Mis lugares: ").append(app.places.savedCount()).append(" guardados · ").append(app.places.history().size()).append(" destinos")
                .append(historyOn() ? "" : " (historial desactivado)").append(app.places.lastError() == null ? "" : " · " + app.places.lastError()).append('\n');
        String e = app.tiles.recentError();
        if (e != null) b.append("Mapas: ").append(e).append('\n');
        for (OfflineMaps.Info i : app.offline.list())
            b.append("Sin conexión: ").append(i.name).append(" · ").append(i.ok() ? (i.enabled ? "activo" : "desactivado") + " · " + MapCatalog.size(i.bytes) : i.error).append('\n');
        String crash = Diag.lastCrash();
        if (crash != null) b.append("\nÚLTIMO CIERRE INESPERADO\n").append(crash).append('\n');
        b.append("\nREGISTRO\n").append(Diag.dump());
        TextView t = ui.label(b.toString(), 14, Ui.TEXT, false);
        t.setIncludeFontPadding(true);
        t.setTextIsSelectable(true);
        t.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(t);
        new AlertDialog.Builder(this).setTitle("Diagnóstico").setView(sv).setPositiveButton("Cerrar", null).show();
    }
    private void showAbout() {
        new AlertDialog.Builder(this).setTitle("Open Maps " + BuildInfo.VERSION)
                .setMessage("Mapa y navegación ligeros, libres y sin rastreo para autoestéreos Android.\n"
                        + "github.com/web-gdl/openmaps\n\n"
                        + "Mapas y datos: © colaboradores de OpenStreetMap (licencia ODbL), openstreetmap.org/copyright\n"

                        + "Búsqueda: Nominatim y Photon.\nRutas: OSRM (servidores de FOSSGIS y del proyecto OSRM).\n"
                        + "Voz: Piper es_MX «claude».\nIconos: Material Icons (Apache 2.0).\n"
                        + "Mapas sin conexión: Mapsforge (LGPL-3.0, github.com/mapsforge/mapsforge) y AndroidSVG (Apache 2.0); "
                        + "archivos de mapa de download.mapsforge.org. Los textos de las licencias van en la app (assets/licencias).\n\n"
                        + "Sin cuenta, sin anuncios y sin rastreo. La app solo se conecta a esos servicios para pedir mapas, "
                        + "búsquedas, rutas y mapas sin conexión.\n\nLas indicaciones son una ayuda: respeta siempre las señales y el reglamento de tránsito.")
                .setPositiveButton("Cerrar", null).show();
    }
}
