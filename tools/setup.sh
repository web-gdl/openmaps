#!/bin/sh
# Descarga las herramientas para compilar Open Maps en tools/bin (unos 230 MB de descarga, ~60 MB en disco).
# Solo hace falta una vez. Requiere curl, unzip, tar con xz y Java 17 o superior.
set -e
cd "$(dirname "$0")"
mkdir -p bin tmp
cd tmp
if [ ! -f ../bin/android.jar ]; then
    echo "· android.jar (API 33) del SDK publicado por AndroidIDE"
    curl -fL -o sdk.tar.xz https://github.com/AndroidIDEOfficial/androidide-tools/releases/download/sdk/android-sdk.tar.xz
    tar xJf sdk.tar.xz android-sdk/platforms/android-33/android.jar android-sdk/platforms/android-33/data/api-versions.xml
    cp android-sdk/platforms/android-33/android.jar ../bin/
    cp android-sdk/platforms/android-33/data/api-versions.xml ../bin/
fi
if [ ! -x ../bin/aapt2 ]; then
    echo "· aapt2 (incluido en apktool 2.11.1)"
    curl -fL -o apktool.jar https://github.com/iBotPeaches/Apktool/releases/download/v2.11.1/apktool_2.11.1.jar
    unzip -o -q apktool.jar 'prebuilt/linux/aapt2_64' 'prebuilt/linux/aapt2' 2>/dev/null || true
    if [ -f prebuilt/linux/aapt2_64 ]; then cp prebuilt/linux/aapt2_64 ../bin/aapt2; else cp prebuilt/linux/aapt2 ../bin/aapt2; fi
    chmod +x ../bin/aapt2
fi
if [ ! -f ../bin/jadx-all.jar ]; then
    echo "· D8 y apksig (incluidos en jadx 1.5.1)"
    curl -fL -o jadx.zip https://github.com/skylot/jadx/releases/download/v1.5.1/jadx-1.5.1.zip
    unzip -o -q jadx.zip lib/jadx-1.5.1-all.jar
    cp lib/jadx-1.5.1-all.jar ../bin/jadx-all.jar
fi
cd .. && rm -rf tmp
if [ ! -f bin/mapsforge.jar ] || [ ! -d bin/mapsforge-assets ]; then
    echo "· lector de mapas sin conexión (Mapsforge y AndroidSVG, compilados desde su código)"
    sh ./mapsforge.sh
fi
ls -l bin
echo "Listo. Ahora: ./build.sh"
