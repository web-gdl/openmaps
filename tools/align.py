#!/usr/bin/env python3
"""Reescribe un APK alineando a 4 bytes las entradas sin comprimir (como zipalign)."""
import sys, zipfile
src, dst = sys.argv[1], sys.argv[2]
STORE = ('.ogg', '.png', '.arsc', '.webp', '.jpg')
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, 'w') as zout:
    for it in zin.infolist():
        data = zin.read(it.filename)
        zi = zipfile.ZipInfo(it.filename, date_time=(2026, 1, 1, 0, 0, 0))
        zi.external_attr = it.external_attr
        stored = it.compress_type == zipfile.ZIP_STORED or it.filename.endswith(STORE)
        zi.compress_type = zipfile.ZIP_STORED if stored else zipfile.ZIP_DEFLATED
        if stored:
            off = zout.fp.tell() + 30 + len(it.filename.encode())
            zi.extra = b'\0' * ((4 - off % 4) % 4)
        zout.writestr(zi, data, compresslevel=9)
