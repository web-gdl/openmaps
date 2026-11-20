#!/usr/bin/env python3
"""Comprueba que el código solo use APIs de Android disponibles en minSdk.
Uso: apicheck.py <api-versions.xml> <carpeta de clases> <minSdk>"""
import sys, re, subprocess, glob, os
import xml.etree.ElementTree as ET
api, classes, minsdk = sys.argv[1], sys.argv[2], int(sys.argv[3])
db = {}
for c in ET.parse(api).getroot().iter('class'):
    e = {'since': int(c.get('since', 1)), 'm': {}, 'sup': []}
    for ch in c:
        if ch.tag in ('extends', 'implements'): e['sup'].append(ch.get('name'))
        elif ch.tag in ('method', 'field'): e['m'][ch.get('name')] = int(ch.get('since', e['since']))
    db[c.get('name')] = e
def find(cls, member, seen=None):
    seen = seen or set()
    if cls in seen or cls not in db: return None
    seen.add(cls)
    e = db[cls]
    if member in e['m']: return max(e['m'][member], 1)
    best = None
    for s in e['sup']:
        r = find(s, member, seen)
        if r is not None: best = r if best is None else min(best, r)
    return best
files = glob.glob(os.path.join(classes, '**', '*.class'), recursive=True)
out = subprocess.run(['javap', '-v', '-p'] + files, capture_output=True, text=True, env={**os.environ, 'JAVA_TOOL_OPTIONS': ''}).stdout
bad, n = set(), 0
sup, ownm, cur = {}, set(), None
for line in out.splitlines():
    m = re.match(r'^(?:public |final |abstract |static )*(?:class|interface) ([\w.$]+)(?: extends ([\w.$]+))?', line)
    if m:
        cur = m.group(1).replace('.', '/'); sup[cur] = (m.group(2) or 'java.lang.Object').replace('.', '/'); continue
    m = re.match(r'^\s+descriptor: (\S+)', line)
    if m and cur and prev: ownm.add((cur, prev + m.group(1) if m.group(1).startswith('(') else prev))
    m2 = re.match(r'^  [\w .<>\[\],$?]*?([\w$<>]+)(\(.*\))?( throws [\w., $]+)?;$', line)
    prev = m2.group(1) if m2 else None
own = set()
for m in re.finditer(r'= Class\s+#\d+\s+//\s+"?([\w/$\[;]+)"?', out):
    c = m.group(1).lstrip('[').removeprefix('L').rstrip(';')
    if c in db and db[c]['since'] > minsdk: bad.add(f'clase {c} (API {db[c]["since"]})')
for m in re.finditer(r'= (Methodref|InterfaceMethodref|Fieldref)\s+\S+\s+//\s+"?([\w/$\[;]+)"?\.("?[\w$<>]+"?):(\S+)', out):
    kind, cls, name, desc = m.groups()
    name = name.strip('"'); cls = cls.lstrip('[').removeprefix('L').rstrip(';')
    own = cls in sup
    if own and name == '<init>': continue
    hops = 0
    while cls in sup and hops < 10:   # clase propia: el miembro puede venir heredado de Android
        if (cls, key0 := (name if kind == 'Fieldref' else name + desc)) in ownm: break
        cls = sup[cls]; hops += 1
    if not (cls.startswith('android/') or cls.startswith('java/') or cls.startswith('javax/') or cls.startswith('org/')):
        continue
    n += 1
    key = name if kind == 'Fieldref' else name + desc
    since = find(cls, key)
    if since is None:
        if own: continue
        if cls in db: bad.add(f'{cls}.{key} no existe en la API pública')
        elif cls.startswith('android/'): bad.add(f'clase desconocida {cls}')
    elif since > minsdk: bad.add(f'{cls}.{key} (API {since})')
print(f'{n} referencias a la plataforma revisadas contra API {minsdk}')
for b in sorted(bad): print('  NO DISPONIBLE:', b)
sys.exit(1 if bad else 0)
