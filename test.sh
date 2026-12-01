#!/bin/sh
# Pruebas de la lógica (Java puro, sin Android).
set -e
cd "$(dirname "$0")"
export JAVA_TOOL_OPTIONS=
rm -rf out/test && mkdir -p out/test
javac -nowarn -d out/test $(find src/com/webgdl/mapa/geo src/com/webgdl/mapa/net src/com/webgdl/mapa/route src/com/webgdl/mapa/search -name '*.java') src/com/webgdl/mapa/offline/MapCatalog.java test/Tests.java
java -cp out/test Tests
