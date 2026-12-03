#!/bin/sh
set -eu
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
./mvnw -q package
exec java --enable-native-access=ALL-UNNAMED -jar target/campusfinder.jar
