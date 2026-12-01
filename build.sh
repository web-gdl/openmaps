#!/bin/sh
# Compila Open Maps sin Gradle: aapt2 -> javac -> D8 -> alinear -> firmar (apksig).
set -e
cd "$(dirname "$0")"
# Herramientas: tools/setup.sh las descarga en tools/bin (o indica las tuyas con estas variables).
T=${TOOLS:-tools/bin}
AJAR=${ANDROID_JAR:-$T/android.jar}
AAPT2=${AAPT2:-$T/aapt2}
JADX=${JADX_JAR:-$T/jadx-all.jar}
MAPSFORGE=${MAPSFORGE_JAR:-$T/mapsforge.jar}
THEME=${MAPSFORGE_ASSETS:-$T/mapsforge-assets}
for f in "$AJAR" "$AAPT2" "$JADX" "$MAPSFORGE" "$THEME/mapsforge/default.xml"; do
    [ -f "$f" ] || { echo "Falta $f: ejecuta primero tools/setup.sh" >&2; exit 1; }
done
# Firma: keystore/release.p12 (no se publica). Si no existe se crea una clave nueva; un APK firmado
# con otra clave no puede instalarse encima del publicado (hay que desinstalar antes).
PASS=${KEYSTORE_PASSWORD:-mapaligero}
VERSION=$(sed -n 's/.*VERSION = "\(.*\)".*/\1/p' src/com/webgdl/mapa/BuildInfo.java)
CODE=$(sed -n 's/.*VERSION_CODE = \([0-9]*\).*/\1/p' src/com/webgdl/mapa/BuildInfo.java)
export JAVA_TOOL_OPTIONS=
rm -rf out/build && mkdir -p out/build/gen out/build/classes out/build/dex keystore
[ -f keystore/release.p12 ] || keytool -genkeypair -keystore keystore/release.p12 -storetype PKCS12 -storepass "$PASS" \
    -alias mapa -keyalg RSA -keysize 2048 -validity 12000 -dname "CN=Open Maps" 2>/dev/null
"$AAPT2" compile --dir res -o out/build/res.zip
# assets de la app + tema del mapa sin conexión
mkdir -p out/build/assets && cp -R assets/. out/build/assets/ && cp -R "$THEME"/. out/build/assets/
"$AAPT2" link -o out/build/base.apk -I "$AJAR" --manifest AndroidManifest.xml -A out/build/assets --java out/build/gen \
    --min-sdk-version 26 --target-sdk-version 27 --version-code "$CODE" --version-name "$VERSION" out/build/res.zip
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$AJAR" -cp "$MAPSFORGE" -d out/build/classes \
    $(find src out/build/gen -name '*.java')
java -cp "$JADX" com.android.tools.r8.D8 --release --min-api 26 --lib "$AJAR" --output out/build/dex \
    $(find out/build/classes -name '*.class') "$MAPSFORGE"
cp out/build/base.apk out/build/unsigned.apk
(cd out/build/dex && zip -q -9 ../unsigned.apk classes.dex)
python3 tools/align.py out/build/unsigned.apk out/build/aligned.apk
[ -f out/build/Sign.class ] || javac -nowarn -cp "$JADX" -d out/build tools/Sign.java
java -cp "$JADX:out/build" Sign keystore/release.p12 "$PASS" out/build/aligned.apk out/OpenMaps.apk
(cd out && sha256sum OpenMaps.apk > SHA256SUMS.txt && ls -l OpenMaps.apk)
