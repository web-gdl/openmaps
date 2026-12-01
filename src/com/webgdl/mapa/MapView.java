package com.webgdl.mapa;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.OverScroller;

import com.webgdl.mapa.geo.Geo;
import com.webgdl.mapa.route.Route;

/** Mapa de teselas con desplazamiento, zoom, giro (rumbo arriba), ruta y marcadores. */
final class MapView extends View implements TileStore.Listener {
    interface Listener {
        void onMapLongPress(double lat, double lon);
        void onMapTouched();
    }

    static final int MIN_Z = 2, MAX_TILE_Z = 19;
    static final double MAX_Z = 20;

    private final TileStore store;
    private final float dp;
    Listener listener;

    // cámara
    private double cx = 0.5, cy = 0.5, zoom = 4, rot = 0;
    private float anchorFx = 0.5f, anchorFy = 0.5f;
    private float tileScale = 1.5f;
    private boolean night;
    private int source = TileStore.OSM;

    // animación de cámara
    private boolean camAnim;
    private double fCx, fCy, fZoom, fRot, tCx, tCy, tZoom, tRot;
    private long camStart, camDur;

    // ubicación
    private boolean hasLoc, locArrow, locAnim;
    private double locX, locY, locBearing, fLocX, fLocY, fLocB, tLocX, tLocY, tLocB;
    private double locLat;
    private float locAcc;
    private long locStart, locDur;

    // ruta y marcadores
    private double[] rx, ry;
    private int routeFrom;
    private boolean routeHead;
    private double headX, headY;
    private boolean hasPin, hasDest;
    private double pinX, pinY, destX, destY;

    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Path path = new Path();
    private final float[] segs = new float[4096];
    private final float[] pt = new float[2];
    private final double[] wpt = new double[2];
    private final int[] missing = new int[3 * 96];
    private final int[] missingSrc = new int[96];

    private final GestureDetector gestures;
    private final ScaleGestureDetector scaler;
    private final OverScroller scroller;
    private int flingX, flingY;

    MapView(Context c, TileStore s) {
        super(c);
        store = s;
        dp = c.getResources().getDisplayMetrics().density;
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        text.setTextSize(12 * dp);
        scroller = new OverScroller(c);
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (scaler.isInProgress()) return true;
                panBy(-dx, -dy);
                touched();
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (scaler.isInProgress()) return true;
                flingX = 0; flingY = 0;
                scroller.fling(0, 0, (int) vx, (int) vy, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE);
                invalidate();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                screenToWorld(e.getX(), e.getY(), wpt);
                double nz = Math.min(MAX_Z, Math.round(zoom) + 1);
                double k = Math.pow(2, zoom - nz);
                startCam(wpt[0] + (cx - wpt[0]) * k, wpt[1] + (cy - wpt[1]) * k, nz, rot, 250);
                touched();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (scaler.isInProgress() || listener == null) return;
                screenToWorld(e.getX(), e.getY(), wpt);
                listener.onMapLongPress(Geo.yToLat(wpt[1]), Geo.xToLon(wrap(wpt[0])));
            }
        });
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                float f = d.getScaleFactor();
                if (f <= 0 || Float.isNaN(f)) return true;
                screenToWorld(d.getFocusX(), d.getFocusY(), wpt);
                double wx = wpt[0], wy = wpt[1];
                zoom = clampZoom(zoom + Math.log(f) / Math.log(2));
                screenToWorld(d.getFocusX(), d.getFocusY(), wpt);
                cx = wrap(cx + wx - wpt[0]);
                cy = clamp01(cy + wy - wpt[1]);
                touched();
                invalidate();
                return true;
            }
        });
        store.setListener(this);
    }

    @Override public void onTileLoaded() { invalidate(); }

    // ---------- cámara ----------
    double centerLat() { return Geo.yToLat(cy); }
    double centerLon() { return Geo.xToLon(cx); }
    double zoom() { return zoom; }
    /** Zoom al que se dirige la cámara (si hay una animación en curso). */
    double targetZoom() { return camAnim ? tZoom : zoom; }
    double rotation() { return rot; }
    boolean night() { return night; }

    void setAnchor(float fx, float fy) { anchorFx = fx; anchorFy = fy; invalidate(); }
    void setTileScale(float s) {
        tileScale = Math.max(1f, Math.min(4f, s));
        store.setOfflineSize(Math.round(256 * tileScale / 64f) * 64);
        invalidate();
    }
    int source() { return source; }
    /** src: fuente de teselas; dark: colores de noche; invert: la fuente no trae estilo oscuro y se invierte. */
    void setStyle(int src, boolean dark, boolean invert) {
        if (source == src && night == dark && (tilePaint.getColorFilter() != null) == invert) return;
        source = src;
        night = dark;
        tilePaint.setColorFilter(invert ? new ColorMatrixColorFilter(new float[]{
                0.50f, -1.25f, -0.13f, 0, 232,
                -0.37f, -0.38f, -0.13f, 0, 232,
                -0.37f, -1.25f, 0.75f, 0, 238,
                0, 0, 0, 1, 0}) : null);
        invalidate();
    }
    void setCenter(double lat, double lon, double z) {
        camAnim = false; scroller.forceFinished(true);
        cx = Geo.lonToX(lon); cy = Geo.latToY(lat); zoom = clampZoom(z);
        invalidate();
    }
    void animateTo(double lat, double lon, double z, double rotation, long ms) {
        scroller.forceFinished(true);
        startCam(Geo.lonToX(lon), Geo.latToY(lat), clampZoom(z), rotation, ms);
    }
    void zoomBy(int d) {
        double base = camAnim ? tZoom : zoom;
        startCam(camAnim ? tCx : cx, camAnim ? tCy : cy, clampZoom(Math.round(base) + d), camAnim ? tRot : rot, 220);
    }
    void rotateTo(double r) { startCam(cx, cy, zoom, r, 300); }
    private void startCam(double x, double y, double z, double r, long ms) {
        fCx = cx; fCy = cy; fZoom = zoom; fRot = rot;
        tCx = x; tCy = clamp01(y); tZoom = z; tRot = r;
        if (tCx - fCx > 0.5) fCx += 1; else if (fCx - tCx > 0.5) fCx -= 1;
        camStart = SystemClock.uptimeMillis(); camDur = Math.max(1, ms);
        camAnim = true;
        invalidate();
    }
    /** Encadra un rectángulo dejando márgenes en píxeles. */
    void fitBounds(double minLat, double minLon, double maxLat, double maxLon, int padL, int padT, int padR, int padB) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) { setCenter((minLat + maxLat) / 2, (minLon + maxLon) / 2, 12); return; }
        double x0 = Geo.lonToX(minLon), x1 = Geo.lonToX(maxLon), y0 = Geo.latToY(maxLat), y1 = Geo.latToY(minLat);
        double aw = Math.max(60, w - padL - padR), ah = Math.max(60, h - padT - padB);
        double z = Math.log(Math.min(aw / Math.max(1e-9, x1 - x0), ah / Math.max(1e-9, y1 - y0)) / (256.0 * tileScale)) / Math.log(2);
        z = clampZoom(Math.min(17, Math.floor(z * 4) / 4));
        double P = 256.0 * tileScale * Math.pow(2, z);
        // el centro del área útil debe caer en el centro del rectángulo
        double ax = w * anchorFx, ay = h * anchorFy;
        double ux = padL + aw / 2 - ax, uy = padT + ah / 2 - ay;
        startCam((x0 + x1) / 2 - ux / P, (y0 + y1) / 2 - uy / P, z, 0, 400);
    }

    // ---------- capas ----------
    void setLocation(double lat, double lon, float acc, double bearing, boolean arrow, long animMs) {
        double x = Geo.lonToX(lon), y = Geo.latToY(lat);
        locLat = lat; locAcc = acc; locArrow = arrow;
        if (!hasLoc || animMs <= 0 || Math.abs(x - locX) > 0.01) {
            locX = x; locY = y; locBearing = bearing; locAnim = false;
        } else {
            fLocX = locX; fLocY = locY; fLocB = locBearing;
            tLocX = x; tLocY = y; tLocB = bearing;
            locStart = SystemClock.uptimeMillis(); locDur = animMs; locAnim = true;
        }
        hasLoc = true;
        invalidate();
    }
    void setRoute(Route r) {
        if (r == null) { rx = null; ry = null; }
        else {
            int n = r.size();
            double[] x = new double[n], y = new double[n];
            for (int i = 0; i < n; i++) { x[i] = Geo.lonToX(r.lon[i]); y[i] = Geo.latToY(r.lat[i]); }
            rx = x; ry = y;
        }
        routeFrom = 0; routeHead = false;
        invalidate();
    }
    /** Durante la navegación solo se dibuja lo que falta, desde la posición ajustada. */
    void setRouteProgress(int segment, double lat, double lon) {
        routeFrom = Math.max(0, segment); routeHead = true;
        headX = Geo.lonToX(lon); headY = Geo.latToY(lat);
    }
    void setPin(double lat, double lon) { hasPin = true; pinX = Geo.lonToX(lon); pinY = Geo.latToY(lat); invalidate(); }
    void clearPin() { hasPin = false; invalidate(); }
    void setDest(double lat, double lon) { hasDest = true; destX = Geo.lonToX(lon); destY = Geo.latToY(lat); invalidate(); }
    void clearDest() { hasDest = false; invalidate(); }

    // ---------- gestos ----------
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            scroller.forceFinished(true);
            camAnim = false;
        }
        scaler.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }
    private void touched() { if (listener != null) listener.onMapTouched(); }
    private void panBy(float sx, float sy) {
        double P = scale();
        double th = Math.toRadians(-rot), cos = Math.cos(th), sin = Math.sin(th);
        double ux = sx * cos + sy * sin, uy = -sx * sin + sy * cos;
        cx = wrap(cx - ux / P);
        cy = clamp01(cy - uy / P);
        invalidate();
    }
    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            int x = scroller.getCurrX(), y = scroller.getCurrY();
            panBy(x - flingX, y - flingY);
            flingX = x; flingY = y;
        }
    }

    // ---------- geometría ----------
    private double scale() { return 256.0 * tileScale * Math.pow(2, zoom); }
    private static double clampZoom(double z) { return Math.max(MIN_Z, Math.min(MAX_Z, z)); }
    private static double clamp01(double v) { return Math.max(0.02, Math.min(0.98, v)); }
    private static double wrap(double x) { x %= 1; return x < 0 ? x + 1 : x; }

    private void screenToWorld(float sx, float sy, double[] out) {
        double P = scale();
        double th = Math.toRadians(-rot), cos = Math.cos(th), sin = Math.sin(th);
        double dx = sx - getWidth() * anchorFx, dy = sy - getHeight() * anchorFy;
        out[0] = cx + (dx * cos + dy * sin) / P;
        out[1] = cy + (-dx * sin + dy * cos) / P;
    }
    private void worldToScreen(double wx, double wy, double P, double cos, double sin, float[] out) {
        double ddx = wx - cx;
        if (ddx > 0.5) ddx -= 1; else if (ddx < -0.5) ddx += 1;
        double dx = ddx * P, dy = (wy - cy) * P;
        out[0] = (float) (getWidth() * anchorFx + dx * cos - dy * sin);
        out[1] = (float) (getHeight() * anchorFy + dx * sin + dy * cos);
    }
    private static double lerpAngle(double a, double b, double t) { return a + Geo.angleDiff(b, a) * t; }

    private boolean stepAnimations() {
        long now = SystemClock.uptimeMillis();
        boolean more = false;
        if (camAnim) {
            double t = Math.min(1.0, (now - camStart) / (double) camDur);
            cx = wrap(fCx + (tCx - fCx) * t);
            cy = fCy + (tCy - fCy) * t;
            zoom = fZoom + (tZoom - fZoom) * t;
            rot = lerpAngle(fRot, tRot, t);
            if (t >= 1) { camAnim = false; rot = ((tRot % 360) + 360) % 360; } else more = true;
        }
        if (locAnim) {
            double t = Math.min(1.0, (now - locStart) / (double) locDur);
            locX = fLocX + (tLocX - fLocX) * t;
            locY = fLocY + (tLocY - fLocY) * t;
            locBearing = lerpAngle(fLocB, tLocB, t);
            if (t >= 1) locAnim = false; else more = true;
        }
        return more;
    }

    // ---------- dibujo ----------
    @Override protected void onDraw(Canvas c) {
        boolean more = stepAnimations();
        final int w = getWidth(), h = getHeight();
        final float ax = w * anchorFx, ay = h * anchorFy;
        c.drawColor(night ? 0xFF22262B : 0xFFEDEBE6);

        final int zt = Math.max(MIN_Z, Math.min(MAX_TILE_Z, (int) Math.floor(zoom + 0.5)));
        final double P = scale();
        final int n = 1 << zt;
        final double T = P / n;
        final double th = Math.toRadians(-rot), cos = Math.cos(th), sin = Math.sin(th);

        // rectángulo visible en el plano sin girar, relativo al punto de anclaje
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double dx = ((i & 1) == 0 ? 0 : w) - ax, dy = ((i & 2) == 0 ? 0 : h) - ay;
            double ux = dx * cos + dy * sin, uy = -dx * sin + dy * cos;
            if (ux < minX) minX = ux; if (ux > maxX) maxX = ux;
            if (uy < minY) minY = uy; if (uy > maxY) maxY = uy;
        }
        final double ox = cx * P, oy = cy * P;   // píxeles de mundo del centro
        int x0 = (int) Math.floor((ox + minX) / T), x1 = (int) Math.floor((ox + maxX) / T);
        int y0 = Math.max(0, (int) Math.floor((oy + minY) / T)), y1 = Math.min(n - 1, (int) Math.floor((oy + maxY) / T));

        c.save();
        if (rot != 0) c.rotate((float) -rot, ax, ay);
        int miss = 0;
        boolean anyMissing = false;
        for (int ty = y0; ty <= y1; ty++) {
            float top = Math.round(ay + ty * T - oy), bottom = Math.round(ay + (ty + 1) * T - oy);
            for (int tx = x0; tx <= x1; tx++) {
                float left = Math.round(ax + tx * T - ox), right = Math.round(ax + (tx + 1) * T - ox);
                int xx = ((tx % n) + n) % n;
                dst.set(left, top, right, bottom);
                int src = store.sourceFor(zt, xx, ty);
                Bitmap b = store.peek(src, zt, xx, ty);
                if (b != null) c.drawBitmap(b, null, dst, tilePaint);
                else {
                    drawFallback(c, src, zt, xx, ty);
                    anyMissing = true;
                    if (miss < missing.length - 2) {
                        int ddx = 2 * tx - x0 - x1, ddy = 2 * ty - y0 - y1;
                        missing[miss++] = xx; missing[miss++] = ty; missing[miss++] = ddx * ddx + ddy * ddy;
                        missingSrc[miss / 3 - 1] = src;
                    }
                }
            }
        }
        // se piden primero las lejanas: el almacén carga antes lo último pedido (el centro)
        while (miss > 0) {
            int far = 0;
            for (int i = 3; i < miss; i += 3) if (missing[i + 2] > missing[far + 2]) far = i;
            store.get(missingSrc[far / 3], zt, missing[far], missing[far + 1]);
            miss -= 3;
            missingSrc[far / 3] = missingSrc[miss / 3];
            missing[far] = missing[miss]; missing[far + 1] = missing[miss + 1]; missing[far + 2] = missing[miss + 2];
        }
        if (rx != null) drawRoute(c, P, ax, ay, ax + (float) minX, ay + (float) minY, ax + (float) maxX, ay + (float) maxY);
        c.restore();

        // marcadores, siempre derechos
        if (hasDest) { worldToScreen(destX, destY, P, cos, sin, pt); drawPin(c, pt[0], pt[1], 0xFF2E7D32); }
        if (hasPin) { worldToScreen(pinX, pinY, P, cos, sin, pt); drawPin(c, pt[0], pt[1], 0xFFD32F2F); }
        if (hasLoc) {
            worldToScreen(locX, locY, P, cos, sin, pt);
            float r = (float) (locAcc / Geo.metersPerUnit(locLat) * P);
            if (locAcc > 12 && r > 14 * dp && r < w) {
                fill.setStyle(Paint.Style.FILL); fill.setColor(0x302979FF);
                c.drawCircle(pt[0], pt[1], r, fill);
            }
            if (locArrow) drawArrow(c, pt[0], pt[1], (float) (locBearing - rot));
            else {
                fill.setStyle(Paint.Style.FILL);
                fill.setColor(0xFFFFFFFF); c.drawCircle(pt[0], pt[1], 11 * dp, fill);
                fill.setColor(0xFF2979FF); c.drawCircle(pt[0], pt[1], 8 * dp, fill);
            }
        }
        // atribución obligatoria de OpenStreetMap
        String att = "© OpenStreetMap";
        float tw = text.measureText(att);
        fill.setStyle(Paint.Style.FILL); fill.setColor(night ? 0xB0000000 : 0xB0FFFFFF);
        c.drawRect(w - tw - 10 * dp, h - 20 * dp, w, h, fill);
        text.setColor(night ? 0xFFDDDDDD : 0xFF333333);
        c.drawText(att, w - tw - 5 * dp, h - 6 * dp, text);

        if (more) postInvalidateDelayed(30);
        else if (anyMissing) postInvalidateDelayed(2500);   // reintenta las teselas que fallaron
    }

    private void drawFallback(Canvas c, int from, int z, int x, int y) {
        for (int d = 1; d <= 5 && z - d >= 0; d++) {
            Bitmap b = store.peek(from, z - d, x >> d, y >> d);
            if (b == null) continue;
            int size = b.getWidth() >> d;
            if (size < 2) return;
            int sx = (x - ((x >> d) << d)) * size, sy = (y - ((y >> d) << d)) * size;
            src.set(sx, sy, sx + size, sy + size);
            c.drawBitmap(b, src, dst, tilePaint);
            return;
        }
    }

    private void drawRoute(Canvas c, double P, float ax, float ay, float L, float T, float R, float B) {
        final double[] xs = rx, ys = ry;
        final int n = xs.length;
        int i = Math.min(routeFrom, n - 1);
        float m = 12 * dp;
        L -= m; T -= m; R += m; B += m;
        double bx = cx, by = cy;
        double lx, ly;
        if (routeHead) { lx = ax + (headX - bx) * P; ly = ay + (headY - by) * P; i++; }
        else { lx = ax + (xs[i] - bx) * P; ly = ay + (ys[i] - by) * P; i++; }
        int cnt = 0;
        for (; i < n; i++) {
            double x = ax + (xs[i] - bx) * P, y = ay + (ys[i] - by) * P;
            if (i < n - 1 && Math.abs(x - lx) + Math.abs(y - ly) < 2.5) continue;
            if (!((lx < L && x < L) || (lx > R && x > R) || (ly < T && y < T) || (ly > B && y > B))) {
                // recorte de Liang–Barsky para no pasar coordenadas enormes a la GPU
                double t0 = 0, t1 = 1, dx = x - lx, dy = y - ly;
                boolean ok = true;
                for (int e = 0; e < 4 && ok; e++) {
                    double p = e == 0 ? -dx : e == 1 ? dx : e == 2 ? -dy : dy;
                    double q = e == 0 ? lx - L : e == 1 ? R - lx : e == 2 ? ly - T : B - ly;
                    if (p == 0) { if (q < 0) ok = false; }
                    else {
                        double r = q / p;
                        if (p < 0) { if (r > t1) ok = false; else if (r > t0) t0 = r; }
                        else { if (r < t0) ok = false; else if (r < t1) t1 = r; }
                    }
                }
                if (ok) {
                    segs[cnt++] = (float) (lx + dx * t0); segs[cnt++] = (float) (ly + dy * t0);
                    segs[cnt++] = (float) (lx + dx * t1); segs[cnt++] = (float) (ly + dy * t1);
                    if (cnt == segs.length) { flushRoute(c, cnt); cnt = 0; }
                }
            }
            lx = x; ly = y;
        }
        if (cnt > 0) flushRoute(c, cnt);
    }
    private void flushRoute(Canvas c, int cnt) {
        linePaint.setStrokeWidth(11 * dp); linePaint.setColor(night ? 0xFF0B2A55 : 0xFF0D47A1);
        c.drawLines(segs, 0, cnt, linePaint);
        linePaint.setStrokeWidth(7 * dp); linePaint.setColor(night ? 0xFF4FC3F7 : 0xFF2979FF);
        c.drawLines(segs, 0, cnt, linePaint);
    }

    private void drawPin(Canvas c, float x, float y, int color) {
        float r = 13 * dp, hgt = 34 * dp;
        path.rewind();
        path.moveTo(x, y);
        path.cubicTo(x - r * 0.35f, y - hgt * 0.45f, x - r, y - hgt * 0.55f, x - r, y - hgt + r);
        path.arcTo(x - r, y - hgt, x + r, y - hgt + 2 * r, 180, 180, false);
        path.cubicTo(x + r, y - hgt * 0.55f, x + r * 0.35f, y - hgt * 0.45f, x, y);
        path.close();
        fill.setStyle(Paint.Style.FILL); fill.setColor(color);
        c.drawPath(path, fill);
        fill.setStyle(Paint.Style.STROKE); fill.setStrokeWidth(2 * dp); fill.setColor(0xFFFFFFFF);
        c.drawPath(path, fill);
        fill.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y - hgt + r, 4.5f * dp, fill);
    }

    private void drawArrow(Canvas c, float x, float y, float deg) {
        float s = 20 * dp;
        c.save();
        c.rotate(deg, x, y);
        path.rewind();
        path.moveTo(x, y - s);
        path.lineTo(x + s * 0.72f, y + s * 0.78f);
        path.lineTo(x, y + s * 0.38f);
        path.lineTo(x - s * 0.72f, y + s * 0.78f);
        path.close();
        fill.setStyle(Paint.Style.FILL); fill.setColor(0xFF2979FF);
        c.drawPath(path, fill);
        fill.setStyle(Paint.Style.STROKE); fill.setStrokeWidth(3 * dp); fill.setStrokeJoin(Paint.Join.ROUND); fill.setColor(0xFFFFFFFF);
        c.drawPath(path, fill);
        c.restore();
    }
}
