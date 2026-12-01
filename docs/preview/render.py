#!/usr/bin/env python3
"""Genera las imágenes de docs/screenshots/.

Son ilustraciones (no capturas reales): reproducen las medidas, colores e iconos del código
(Ui.java, MainActivity.java y res/drawable) sobre un mapa de ejemplo dibujado aquí mismo, con
calles y nombres inventados. Los colores de noche usan la misma matriz que MapView.setStyle().

Uso:
    python3 docs/preview/render.py <carpeta con Roboto-*.ttf>
Necesita Node con @resvg/resvg-js@2 (npm install @resvg/resvg-js@2) y Pillow para reducir colores.
"""
import base64, math, os, random, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, '..', '..'))
OUT = os.path.join(ROOT, 'docs', 'screenshots')
DRAW = os.path.join(ROOT, 'res', 'drawable')

# ---------------------------------------------------------------- colores de la app (Ui.java)
CARD = 'rgba(26,30,35,0.95)'
TEXT, SUB, ACCENT = '#FFFFFF', '#B6BEC6', '#4FC3F7'
BLUE, GREEN, RED, GRAY = '#1565C0', '#1E7B3C', '#C62828', '#37404A'

def icon(name, x, y, size, color='#FFFFFF'):
    """Icono del propio proyecto (res/drawable/ic_*.xml, viewport 24)."""
    xml = open(os.path.join(DRAW, f'ic_{name}.xml')).read()
    paths = re.findall(r'pathData="([^"]+)"', xml)
    s = size / 24.0
    return f'<g transform="translate({x:.1f},{y:.1f}) scale({s:.4f})">' + ''.join(
        f'<path d="{d}" fill="{color}"/>' for d in paths) + '</g>'

def esc(t):
    return t.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')

def text(x, y, t, size, color=TEXT, weight=400, anchor='start', extra=''):
    return (f'<text x="{x:.1f}" y="{y:.1f}" font-family="Roboto" font-size="{size}" font-weight="{weight}" '
            f'fill="{color}" text-anchor="{anchor}" {extra}>{esc(t)}</text>')

def card(x, y, w, h, color=CARD, r=14):
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{color}" filter="url(#sombra)"/>'

def button(x, y, w, h, label, color):
    return (f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="12" fill="{color}"/>'
            + text(x + w / 2, y + h / 2 + 7, label, 19, weight=700, anchor='middle'))

DEFS = '''<defs>
  <filter id="sombra" x="-10%" y="-10%" width="120%" height="140%">
    <feDropShadow dx="0" dy="3" stdDeviation="4" flood-color="#000" flood-opacity="0.35"/>
  </filter>
</defs>'''

# ---------------------------------------------------------------- mapa de ejemplo
# Colores al estilo de OpenStreetMap Carto.
LAND, BLOCK, BUILD, PARK, WATER = '#F2EFE9', '#E6E1DA', '#D9D0C9', '#C8E6A8', '#AAD3DF'
RES, RES_C, TER, TER_C, PRI, PRI_C = '#FFFFFF', '#CFC8BF', '#F7FABF', '#C9C58A', '#FCD6A4', '#C9A06A'
LABEL, HALO = '#2B2B2B', '#FFFFFF'

def night(hexcolor):
    """Misma ColorMatrix que MapView.setStyle() cuando invierte el mapa de noche."""
    h = hexcolor.lstrip('#')
    r, g, b = int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)
    rr = 0.50 * r - 1.25 * g - 0.13 * b + 232
    gg = -0.37 * r - 0.38 * g - 0.13 * b + 232
    bb = -0.37 * r - 1.25 * g + 0.75 * b + 238
    c = lambda v: max(0, min(255, int(round(v))))
    return '#%02X%02X%02X' % (c(rr), c(gg), c(bb))

V_NAMES = ['Calle Allende', 'Calle Morelos', 'Av. Juárez', 'Calle Ocampo', 'Calle Galeana', 'Av. Colón',
           'Calle Pino', 'Calle Cedro', 'Av. Lerdo', 'Calle Rayón', 'Calle Abasolo', 'Av. Madero',
           'Calle Nogal', 'Calle Olmo', 'Av. Libertad', 'Calle Roble', 'Calle Fresno', 'Av. Unión']
H_NAMES = ['Calle Zaragoza', 'Calle Hidalgo', 'Av. Revolución', 'Calle Moctezuma', 'Calle Bravo',
           'Calle Aldama', 'Av. Independencia', 'Calle Mina', 'Calle Victoria', 'Calle Arista',
           'Calle Herrera', 'Av. Reforma', 'Calle Constitución', 'Calle Guerrero']

class City:
    """Ciudad de ejemplo en coordenadas de mundo (px a zoom 1×). sx, sy = separación de calles."""
    sx, sy = 120, 96
    def street(self, kind, axis, i):
        if axis == 'v':
            return 'pri' if i % 6 == 2 else 'ter' if i % 3 == 2 else 'res'
        return 'pri' if i % 5 == 2 else 'ter' if i % 3 == 0 else 'res'

def map_layer(w, h, cx, cy, scale=1.0, rot=0.0, dark=False, route=None, seed=7, labels=True):
    """Dibuja el mapa: el punto de mundo (cx, cy) queda en el centro del lienzo w×h."""
    C = City()
    col = (lambda c: night(c)) if dark else (lambda c: c)
    out = [f'<rect width="{w}" height="{h}" fill="{col(LAND)}"/>']
    out.append(f'<g transform="translate({w/2:.1f},{h/2:.1f}) rotate({-rot:.2f}) scale({scale}) translate({-cx:.1f},{-cy:.1f})">')
    rnd = random.Random(seed)
    span = int(max(w, h) / scale / 2) + 400
    x0, x1 = int((cx - span) // C.sx) - 1, int((cx + span) // C.sx) + 1
    y0, y1 = int((cy - span) // C.sy) - 1, int((cy + span) // C.sy) + 1
    # manzanas, edificios y parques
    for i in range(x0, x1):
        for j in range(y0, y1):
            bx, by = i * C.sx + 7, j * C.sy + 7
            bw, bh = C.sx - 14, C.sy - 14
            if (i * 7 + j * 3) % 23 == 0 or (i, j) in ((3, 2), (3, 3), (4, 2)):
                out.append(f'<rect x="{bx}" y="{by}" width="{bw}" height="{bh}" rx="3" fill="{col(PARK)}"/>')
                continue
            out.append(f'<rect x="{bx}" y="{by}" width="{bw}" height="{bh}" rx="2" fill="{col(BLOCK)}"/>')
            for _ in range(rnd.randint(2, 5)):
                ww, hh = rnd.randint(18, 40), rnd.randint(14, 30)
                xx, yy = bx + rnd.randint(3, max(4, bw - ww - 3)), by + rnd.randint(3, max(4, bh - hh - 3))
                out.append(f'<rect x="{xx}" y="{yy}" width="{ww}" height="{hh}" fill="{col(BUILD)}"/>')
    # río
    rx0 = x0 * C.sx
    out.append(f'<path d="M{rx0},{9.5*C.sy} C{rx0+700},{8.2*C.sy} {rx0+900},{11.8*C.sy} {x1*C.sx},{10.6*C.sy}" '
               f'stroke="{col(WATER)}" stroke-width="46" fill="none"/>')
    # calles: primero los bordes, luego el relleno, por tipo
    widths = {'res': (11, 8), 'ter': (16, 12), 'pri': (21, 16)}
    fills = {'res': (RES_C, RES), 'ter': (TER_C, TER), 'pri': (PRI_C, PRI)}
    lines = {k: [] for k in widths}
    for i in range(x0, x1 + 1):
        lines[C.street(None, 'v', i)].append((i * C.sx, y0 * C.sy, i * C.sx, y1 * C.sy))
    for j in range(y0, y1 + 1):
        lines[C.street(None, 'h', j)].append((x0 * C.sx, j * C.sy, x1 * C.sx, j * C.sy))
    lines['ter'].append((x0 * C.sx, y1 * C.sy * 0.9, x1 * C.sx, y0 * C.sy * 0.2))   # avenida diagonal
    for kind in ('res', 'ter', 'pri'):
        cw, fw = widths[kind]
        cc, fc = fills[kind]
        for (a, b, c, d) in lines[kind]:
            out.append(f'<line x1="{a}" y1="{b}" x2="{c}" y2="{d}" stroke="{col(cc)}" stroke-width="{cw}"/>')
        for (a, b, c, d) in lines[kind]:
            out.append(f'<line x1="{a}" y1="{b}" x2="{c}" y2="{d}" stroke="{col(fc)}" stroke-width="{fw}" stroke-linecap="round"/>')
    if route:
        pts = ' '.join(f'{x},{y}' for x, y in route)
        out.append(f'<polyline points="{pts}" fill="none" stroke="{"#0B2A55" if dark else "#0D47A1"}" '
                   f'stroke-width="{11/scale:.2f}" stroke-linejoin="round" stroke-linecap="round"/>')
        out.append(f'<polyline points="{pts}" fill="none" stroke="{"#4FC3F7" if dark else "#2979FF"}" '
                   f'stroke-width="{7/scale:.2f}" stroke-linejoin="round" stroke-linecap="round"/>')
    # nombres de calles y lugares (giran con el mapa, como en las teselas)
    if labels:
        ls = 11.5
        halo = f'stroke="{col(HALO)}" stroke-width="3" paint-order="stroke" stroke-linejoin="round"'
        for i in range(x0, x1 + 1):
            for j in range(y0, y1):
                if (i + j) % 3: continue
                x, y = i * C.sx, j * C.sy + C.sy / 2
                out.append(f'<g transform="translate({x},{y}) rotate(-90)">'
                           + text(0, 4, V_NAMES[i % len(V_NAMES)], ls, col(LABEL), 400, 'middle', halo) + '</g>')
        for j in range(y0, y1 + 1):
            for i in range(x0, x1):
                if (i + 2 * j) % 3: continue
                x, y = i * C.sx + C.sx / 2, j * C.sy
                out.append(text(x, y + 4, H_NAMES[j % len(H_NAMES)], ls, col(LABEL), 400, 'middle', halo))
        out.append(text(4 * C.sx, 2.95 * C.sy, 'Parque Morelos', 13, col('#3D6B21'), 500, 'middle', halo))
        out.append(text(rx0 + 620, 9.45 * C.sy, 'Río Blanco', 13, col('#3A6E8C'), 500, 'middle',
                        halo.replace(HALO, WATER).replace(col(HALO), col(WATER))))
    out.append('</g>')
    # atribución obligatoria (MapView.onDraw)
    att = '© OpenStreetMap'
    tw = 92
    out.append(f'<rect x="{w-tw-10}" y="{h-20}" width="{tw+10}" height="20" fill="{"rgba(0,0,0,0.69)" if dark else "rgba(255,255,255,0.69)"}"/>')
    out.append(text(w - tw - 5, h - 6, att, 12, '#DDDDDD' if dark else '#333333'))
    return ''.join(out)

def world_to_screen(px, py, w, h, cx, cy, scale, rot):
    dx, dy = (px - cx) * scale, (py - cy) * scale
    a = math.radians(-rot)
    return w / 2 + dx * math.cos(a) - dy * math.sin(a), h / 2 + dx * math.sin(a) + dy * math.cos(a)

# ---------------------------------------------------------------- piezas de la interfaz
def location_dot(x, y, acc=0):
    s = ''
    if acc: s += f'<circle cx="{x}" cy="{y}" r="{acc}" fill="rgba(41,121,255,0.19)"/>'
    return s + f'<circle cx="{x}" cy="{y}" r="11" fill="#FFF"/><circle cx="{x}" cy="{y}" r="8" fill="#2979FF"/>'

def nav_arrow(x, y, deg=0, s=20):
    pts = [(0, -s), (s * .72, s * .78), (0, s * .38), (-s * .72, s * .78)]
    p = ' '.join(f'{x+px:.1f},{y+py:.1f}' for px, py in pts)
    return (f'<g transform="rotate({deg},{x},{y})"><polygon points="{p}" fill="#2979FF" stroke="#FFF" '
            f'stroke-width="3" stroke-linejoin="round"/></g>')

def pin(x, y, color):
    r, hgt = 13, 34
    d = (f'M{x},{y} C{x-r*.35},{y-hgt*.45} {x-r},{y-hgt*.55} {x-r},{y-hgt+r} '
         f'A{r},{r} 0 0 1 {x+r},{y-hgt+r} C{x+r},{y-hgt*.55} {x+r*.35},{y-hgt*.45} {x},{y} Z')
    return (f'<path d="{d}" fill="{color}" stroke="#FFF" stroke-width="2"/>'
            f'<circle cx="{x}" cy="{y-hgt+r}" r="4.5" fill="#FFF"/>')

def fabs(w, h, right=12):
    s, gap = 66, 10
    total = 3 * s + 2 * gap
    x = w - right - s
    y = (h - total) / 2
    out = ''
    for k, name in enumerate(('add', 'remove', 'my_location')):
        yy = y + k * (s + gap)
        out += f'<circle cx="{x+s/2}" cy="{yy+s/2}" r="33" fill="{CARD}" filter="url(#sombra)"/>' + icon(name, x + 17, yy + 17, 32)
    return out

def search_bar(x, y, w, query='', caret=False):
    out = card(x, y, w, 60)
    out += icon('search', x + 14, y + 14, 32)
    tx = x + 64
    if query:
        out += text(tx, y + 37, query, 20)
        if caret: out += f'<rect x="{tx + 0.53*20*len(query) + 3:.1f}" y="{y+17}" width="2" height="26" fill="{ACCENT}"/>'
    else:
        out += text(tx, y + 37, 'Buscar lugares', 20, SUB)
    xr = x + w
    if query: out += icon('close', xr - 56 * 3 + 16, y + 16, 24)   # la X solo con texto
    out += icon('bookmarks', xr - 112 + 15, y + 17, 26)
    out += icon('settings', xr - 56 + 15, y + 17, 26)
    return out

def row(x, y, w, ic, title, sub=None, right=None, ic_color='#FFFFFF', h=70):
    out = ''
    if ic: out += icon(ic, x + 14, y + (h - 34) / 2, 34, ic_color)
    tx = x + 14 + 34 + 14
    if sub:
        out += text(tx, y + h / 2 - 4, title, 19) + text(tx, y + h / 2 + 18, sub, 15, SUB)
    else:
        out += text(tx, y + h / 2 + 7, title, 19)
    if right: out += text(x + w - 14, y + h / 2 + 6, right, 16, SUB, anchor='end')
    return out

def svg(w, h, body, scale=1):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" '
            f'width="{w*scale}" height="{h*scale}" viewBox="0 0 {w} {h}">{DEFS}{body}</svg>')

# ---------------------------------------------------------------- pantallas
W, H, M, CW = 1024, 600, 12, 440        # pantalla del estéreo (1 dp = 1 px) y tarjetas
CX, CY = 3.55 * 120, 3.9 * 96            # centro del mapa en las vistas de exploración

def screen_browse():
    b = map_layer(W, H, CX, CY, 1.0, 8)
    b += location_dot(W / 2, H / 2, 26)
    b += search_bar(M, M, CW) + fabs(W, H)
    return svg(W, H, b)

def screen_search():
    b = map_layer(W, H, CX, CY, 1.0, 8) + location_dot(W / 2, H / 2, 26)
    b += search_bar(M, M, CW, 'farmacia', True) + fabs(W, H)
    rows = [
        ('star', 'Farmacia de la esquina', 'Calle Ocampo 77, Centro', '250 m', '#FFD54F'),
        ('place', 'Farmacia Central', 'Farmacia · Av. Juárez 1250, Centro', '350 m', '#FFFFFF'),
        ('place', 'Farmacia La Esperanza', 'Farmacia · Calle Morelos 88, Centro', '900 m', '#FFFFFF'),
        ('place', 'Farmacia Santa Fe', 'Farmacia · Av. Revolución 410', '1.4 km', '#FFFFFF'),
        ('place', 'Farmacia del Parque', 'Farmacia · Calle Hidalgo 22, Las Flores', '2.1 km', '#FFFFFF'),
        ('place', 'Farmacia San Rafael', 'Farmacia · Av. Colón 3010, San Rafael', '3.8 km', '#FFFFFF'),
    ]
    y = M + 68
    b += card(M, y, CW, len(rows) * 70)
    for k, (ic, t, s, r, c) in enumerate(rows):
        b += row(M, y + k * 70, CW, ic, t, s, r, c)
    return svg(W, H, b)

def screen_place():
    b = map_layer(W, H, CX, CY, 1.0, 8)
    px, py = world_to_screen(4 * 120, 2.5 * 96, W, H, CX, CY, 1.0, 8)
    b += location_dot(W / 2 + 60, H / 2 + 120, 26)
    b += pin(px, py, '#D32F2F')
    b += search_bar(M, M, CW, 'Parque Morelos') + fabs(W, H)
    ch = 14 + 22 + 4 + 2 * 19 + 12 + 58 + 14
    y = H - M - ch
    b += card(M, y, CW, ch)
    b += text(M + 16, y + 14 + 20, 'Parque Morelos', 22, weight=700)
    b += text(M + 16, y + 14 + 22 + 4 + 16, 'Parque · Calle Morelos, Centro', 16, SUB)
    b += text(M + 16, y + 14 + 22 + 4 + 35, '1.2 km en línea recta', 16, SUB)
    by = y + ch - 14 - 58
    b += button(M + 16, by, CW - 32 - 120, 58, 'Cómo llegar', BLUE)
    b += icon('star_border', M + CW - 16 - 120 + 13, by + 13, 32)
    b += icon('close', M + CW - 16 - 60 + 14, by + 14, 30)
    return svg(W, H, b)

ROUTE = [(1 * 120, 6 * 96), (1 * 120, 4 * 96), (5 * 120, 4 * 96), (5 * 120, 2 * 96), (6.4 * 120, 2 * 96)]

def screen_route():
    cx, cy, sc = 3.9 * 120, 4.0 * 96, 0.82
    b = map_layer(W, H, cx, cy, sc, 0, route=ROUTE)
    sx, sy = world_to_screen(*ROUTE[0], W, H, cx, cy, sc, 0)
    ex, ey = world_to_screen(*ROUTE[-1], W, H, cx, cy, sc, 0)
    b += location_dot(sx, sy) + pin(ex, ey, '#2E7D32')
    b += search_bar(M, M, CW, 'Parque Morelos') + fabs(W, H)
    ch = 14 + 26 + 4 + 16 + 12 + 58 + 14 + 6
    y = H - M - ch
    b += card(M, y, CW, ch)
    b += text(M + 16, y + 14 + 24, '6 min  ·  2.3 km', 26, weight=700)
    b += text(M + 16, y + 14 + 26 + 4 + 17, 'a Parque Morelos', 16, SUB)
    by = y + ch - 14 - 58
    b += button(M + 16, by, CW - 32 - 120, 58, 'Iniciar', GREEN)
    b += icon('list', M + CW - 16 - 120 + 14, by + 14, 30)
    b += icon('close', M + CW - 16 - 60 + 14, by + 14, 30)
    return svg(W, H, b)

def screen_nav(dark=False):
    # rumbo arriba: el auto sube por Av. Juárez y gira a la derecha en la avenida
    ax, ay = 452 + (W - 452 - 84) / 2, 0.68 * H
    sc = 1.6
    car = (5 * 120, 3.55 * 96)
    route = [car, (5 * 120, 2 * 96), (8 * 120, 2 * 96)]
    # el mapa se dibuja con el auto en el punto de anclaje
    mx = car[0] + (W / 2 - ax) / sc
    my = car[1] + (H / 2 - ay) / sc
    b = map_layer(W, H, mx, my, sc, 0, dark=dark, route=route)
    b += nav_arrow(ax, ay)
    # próxima maniobra
    th = 10 + 92 + 10
    b += card(M, M, CW, th, GREEN)
    b += icon('turn_right', M + 10 + 4, M + 10 + 4, 84)
    b += text(M + 112, M + 52, '200 m', 40, weight=700)
    b += text(M + 112, M + 84, 'Gira a la derecha en Av. Revolución', 20)
    # tiempo restante y controles
    bh = 8 + 60 + 8
    y = H - M - bh
    b += card(M, y, CW, bh)
    b += text(M + 16, y + 36, '6 min', 28, weight=700)
    b += text(M + 16, y + 60, '2.3 km  ·  llegada 14:32  ·  48 km/h', 16, SUB)
    b += icon('volume_up', M + CW - 6 - 124 + 13, y + 8 + 13, 34)
    b += f'<circle cx="{M + CW - 6 - 30}" cy="{y + 8 + 30}" r="30" fill="{RED}"/>' + icon('close', M + CW - 6 - 60 + 13, y + 8 + 13, 34)
    b += fabs(W, H)
    return svg(W, H, b)

def dialog(title, tabs_active, rows, w=600, button_label='CERRAR'):
    """AlertDialog oscuro de Theme.Material con pestañas y lista (MainActivity.showMyPlaces)."""
    rh = 70
    tabs_h = 0 if tabs_active is None else 70
    h = 24 + 28 + 16 + tabs_h + len(rows) * rh + 60
    x, y = (W - w) / 2, (H - h) / 2
    out = '<rect width="100%" height="100%" fill="rgba(0,0,0,0.6)"/>'
    out += f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="4" fill="#424242" filter="url(#sombra)"/>'
    out += text(x + 24, y + 24 + 22, title, 20, weight=500)
    ty = y + 24 + 28 + 16
    tw = (w - 24 - 8) / 2
    if tabs_active is not None:
        out += button(x + 12, ty + 8, tw, 54, 'Guardados', GRAY if tabs_active else BLUE)
        out += button(x + 12 + tw + 8, ty + 8, tw, 54, 'Historial', BLUE if tabs_active else GRAY)
    ry = ty + tabs_h
    for k, r in enumerate(rows):
        out += row(x, ry + k * rh, w, *r)
    out += text(x + w - 24, y + h - 22, button_label, 15, ACCENT, 500, 'end')
    return out

def screen_saved():
    b = map_layer(W, H, CX, CY, 1.0, 8) + location_dot(W / 2, H / 2, 26) + search_bar(M, M, CW) + fabs(W, H)
    b += dialog('Mis lugares', False, [
        ('add_location_alt', 'Guardar mi ubicación actual', 'Para volver aquí después', None),
        ('home', 'Casa', 'Casa · Calle Allende 214, Centro', '3.4 km'),
        ('work', 'Oficina', 'Trabajo · Av. Juárez 980, Centro', '1.8 km'),
        ('star', 'Taller de don Pepe', 'Calle Galeana 51, Las Flores', '650 m'),
        ('star', 'Parque Morelos', 'Parque · Calle Morelos, Centro', '1.2 km'),
    ])
    return svg(W, H, b)

def screen_history():
    b = map_layer(W, H, CX, CY, 1.0, 8) + location_dot(W / 2, H / 2, 26) + search_bar(M, M, CW) + fabs(W, H)
    b += dialog('Mis lugares', True, [
        ('history', 'Parque Morelos', 'Hoy 14:20 · 3 veces · Parque · Calle Morelos', '1.2 km'),
        ('history', 'Central de autobuses', 'Ayer 18:05 · Av. Revolución 1500', '6.7 km'),
        ('history', 'Oficina', '12 nov · 9 veces · Av. Juárez 980', '1.8 km'),
        ('history', 'Plaza Las Palmas', '8 nov · 2 veces · Av. Colón 3300', '4.9 km'),
        ('delete', 'Borrar todo el historial', None, None),
    ])
    return svg(W, H, b)

def screen_offline():
    b = map_layer(W, H, CX, CY, 1.0, 8) + location_dot(W / 2, H / 2, 26) + search_bar(M, M, CW) + fabs(W, H)
    b += dialog('Mapas sin conexión', None, [
        ('map', 'México', 'Activo · 686 MB · datos del 28 jun 2026', None),
        ('download', 'Descargar un mapa…', 'Por país o región · conviene usar Wi-Fi', None),
        ('folder_open', 'Elegir un archivo .map…', 'Copiado a una memoria USB o SD', None),
        ('search', 'Buscar mapas en el equipo y en USB', None, None),
    ], w=640)
    return svg(W, H, b)

def screen_phone():
    """Teléfono en vertical: 360×800 dp dibujado a 2× (720×1600)."""
    w, h, cw = 360, 800, 360 - 2 * M
    cx, cy = 4.4 * 120, 3.4 * 96
    b = map_layer(w, h, cx, cy, 1.0, 8)
    px, py = world_to_screen(4 * 120, 2.5 * 96, w, h, cx, cy, 1.0, 8)
    b += location_dot(w / 2 + 40, h / 2 + 150, 26) + pin(px, py, '#D32F2F')
    b += search_bar(M, M, cw)
    s, gap = 66, 10
    for k, name in enumerate(('add', 'remove', 'my_location')):
        yy = (h - 3 * s - 2 * gap) / 2 + k * (s + gap) - 40
        b += f'<circle cx="{w-M-33}" cy="{yy+33}" r="33" fill="{CARD}" filter="url(#sombra)"/>' + icon(name, w - M - 66 + 17, yy + 17, 32)
    ch = 14 + 22 + 4 + 2 * 19 + 12 + 58 + 14
    y = h - M - ch
    b += card(M, y, cw, ch)
    b += text(M + 16, y + 34, 'Parque Morelos', 22, weight=700)
    b += text(M + 16, y + 56, 'Parque · Calle Morelos, Centro', 16, SUB)
    b += text(M + 16, y + 75, '1.2 km en línea recta', 16, SUB)
    by = y + ch - 14 - 58
    b += button(M + 16, by, cw - 32 - 120, 58, 'Cómo llegar', BLUE)
    b += icon('star', M + cw - 16 - 120 + 13, by + 13, 32, '#FFD54F')
    b += icon('close', M + cw - 16 - 60 + 14, by + 14, 30)
    return svg(w, h, b, scale=2)

def app_icon(size):
    """Icono de la app (res/drawable/ic_launcher.xml)."""
    s = size / 96.0
    body = (f'<defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#26A69A"/>'
            f'<stop offset="1" stop-color="#00695C"/></linearGradient></defs>'
            f'<g transform="scale({s})"><rect width="96" height="96" rx="22" fill="url(#g)"/>'
            + icon('navigation', 20, 18, 56) + '</g>')
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}">{body}</svg>'

def cover(nav_png):
    w, h = 1280, 640
    data = base64.b64encode(open(nav_png, 'rb').read()).decode()
    b = ('<defs><linearGradient id="bg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#0F2A2A"/>'
         '<stop offset="1" stop-color="#101418"/></linearGradient>'
         '<linearGradient id="ic" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#26A69A"/>'
         '<stop offset="1" stop-color="#00695C"/></linearGradient></defs>')
    b += f'<rect width="{w}" height="{h}" fill="url(#bg)"/>'
    b += '<g transform="translate(64,88) scale(0.9)"><rect width="96" height="96" rx="22" fill="url(#ic)"/>' + icon('navigation', 20, 18, 56) + '</g>'
    b += text(64, 250, 'Open Maps', 68, weight=700)
    for k, line in enumerate(['Mapa y navegación guiada para', 'autoestéreos Android baratos,', 'libre y sin rastreo.']):
        b += text(66, 310 + k * 38, line, 30, '#CFD8DC')
    chips = ['Mapa sin internet', 'Sin cuenta', 'Voz en español']
    x = 64
    for c in chips:
        cw = 22 + 9.6 * len(c)
        b += f'<rect x="{x}" y="452" width="{cw:.0f}" height="40" rx="20" fill="rgba(79,195,247,0.16)" stroke="#4FC3F7" stroke-width="1.5"/>'
        b += text(x + cw / 2, 478, c, 17, '#E1F5FE', 500, 'middle')
        x += cw + 10
    b += text(64, 560, 'github.com/web-gdl/openmaps', 22, '#80CBC4', 500)
    # estéreo con la pantalla de navegación
    fx, fy, fw = 650, 130, 590
    fh = fw * 600 / 1024
    b += f'<rect x="{fx-22}" y="{fy-22}" width="{fw+44}" height="{fh+44}" rx="18" fill="#05070A" stroke="#2A3138" stroke-width="2" filter="url(#sombra)"/>'
    b += (f'<image x="{fx}" y="{fy}" width="{fw}" height="{fh}" preserveAspectRatio="none" '
          f'xlink:href="data:image/png;base64,{data}" href="data:image/png;base64,{data}"/>')
    b += text(fx + fw / 2, fy + fh + 64, 'Ilustración de la pantalla de navegación (1024×600)', 16, '#78909C', 400, 'middle')
    return svg(w, h, b)

SCREENS = [
    ('01-mapa', screen_browse), ('02-busqueda', screen_search), ('03-lugar', screen_place),
    ('04-ruta', screen_route), ('05-navegacion', lambda: screen_nav(False)),
    ('06-navegacion-noche', lambda: screen_nav(True)), ('07-mis-lugares', screen_saved),
    ('08-historial', screen_history), ('09-telefono', screen_phone), ('10-sin-conexion', screen_offline),
]

def raster(files, fonts):
    subprocess.run(['node', os.path.join(HERE, 'render.js'), fonts] + files, check=True, cwd=HERE)

def shrink(png):
    """Recomprime el PNG sin perder colores (los degradados se ven mal con paleta)."""
    from PIL import Image
    Image.open(png).convert('RGB').save(png, optimize=True, compress_level=9)

def main():
    fonts = sys.argv[1]
    os.makedirs(OUT, exist_ok=True)
    files = []
    for name, fn in SCREENS:
        p = os.path.join(OUT, name + '.svg')
        open(p, 'w').write(fn())
        files.append(p)
    p = os.path.join(OUT, 'icono.svg')
    open(p, 'w').write(app_icon(192))
    files.append(p)
    raster(files, fonts)
    p = os.path.join(OUT, '00-portada.svg')
    open(p, 'w').write(cover(os.path.join(OUT, '05-navegacion.png')))
    raster([p], fonts)
    for f in sorted(os.listdir(OUT)):
        if f.endswith('.png'): shrink(os.path.join(OUT, f))
    for f in os.listdir(OUT):
        if f.endswith('.svg'): os.remove(os.path.join(OUT, f))

if __name__ == '__main__':
    main()
