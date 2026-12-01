#!/bin/sh
# Compila el lector de mapas sin conexión (Mapsforge + AndroidSVG) desde su código fuente, en versiones
# fijas, y deja en tools/bin: mapsforge.jar y mapsforge-assets/ (tema «default» con sus símbolos).
# Lo llama tools/setup.sh. Requiere git, javac y tools/bin/android.jar.
set -eu
cd "$(dirname "$0")"
MAPSFORGE_COMMIT=f136dce0d3c02f25cf50fb79001d31db7fb08b21   # mapsforge/mapsforge, 17-nov-2026 (LGPL-3.0)
ANDROIDSVG_TAG=Release_1.4                                   # BigBadaboom/androidsvg (Apache 2.0)
AJAR=bin/android.jar
[ -f "$AJAR" ] || { echo "Falta $AJAR: ejecuta tools/setup.sh" >&2; exit 1; }
rm -rf tmp/mf && mkdir -p tmp/mf && cd tmp/mf
git init -q mapsforge && git -C mapsforge fetch -q --depth 1 https://github.com/mapsforge/mapsforge "$MAPSFORGE_COMMIT" && git -C mapsforge checkout -q FETCH_HEAD
git clone -q --depth 1 --branch "$ANDROIDSVG_TAG" https://github.com/BigBadaboom/androidsvg androidsvg
find mapsforge/mapsforge-core/src/main/java mapsforge/mapsforge-map/src/main/java \
     mapsforge/mapsforge-map-reader/src/main/java mapsforge/mapsforge-themes/src/main/java \
     mapsforge/mapsforge-map-android/src/main/java androidsvg/androidsvg/src/main/java \
     -name '*.java' ! -name SVGImageView.java > srcs.txt
mkdir classes
JAVA_TOOL_OPTIONS= javac -nowarn -Xlint:none -source 8 -target 8 -encoding UTF-8 \
    -bootclasspath "../../$AJAR" -cp "../../$AJAR" -d classes @srcs.txt
(cd classes && jar cf ../../../bin/mapsforge.jar .)
# Tema: default.xml y solo los símbolos y tramas que usa
R=mapsforge/mapsforge-themes/src/main/resources/assets
OUT=../../bin/mapsforge-assets
rm -rf "$OUT" && mkdir -p "$OUT/mapsforge"
cp "$R/mapsforge/default.xml" "$OUT/mapsforge/"
grep -o 'src="jar:[^"]*"' "$R/mapsforge/default.xml" | sed 's/src="jar://; s/"$//' | sort -u | while read -r f; do
    mkdir -p "$OUT/$(dirname "$f")" && cp "$R/$f" "$OUT/$f"
done
cp mapsforge/COPYING.LESSER ../../bin/mapsforge-LICENSE.txt
cd ../.. && rm -rf tmp/mf
echo "mapsforge.jar: $(du -h bin/mapsforge.jar | cut -f1) · tema: $(find bin/mapsforge-assets -type f | wc -l) archivos"
