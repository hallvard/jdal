#!/bin/sh
# Prepares the map page and serves it. Build jdal and start the data server first, see README.md.
set -eu
cd "$(dirname "$0")"
root=../..
mkdir -p generated

# NGU's icons: copied, as they cannot be loaded from a page of another origin
sprites=https://geo.ngu.no/kart/images/sprites/nadag
for f in sprite.json sprite.png sprite@2x.json sprite@2x.png; do
  [ -f "generated/$f" ] || curl -sSf -o "generated/$f" "$sprites/$f" || echo "no $f"
done

cp $root/jdal-styling-maplibre/src/main/resources/dev/jdal/styling/maplibre/jdal-images.js generated/

classpath=
for m in jdal-core jdal-feature jdal-geom jdal-config jdal-expr jdal-vsi jdal-srs jdal-json \
    jdal-styling jdal-styling-sld jdal-styling-svg jdal-styling-maplibre; do
  classpath="$classpath$root/$m/target/$m-0.1.0-SNAPSHOT.jar:"
done
java -cp "$classpath" Convert.java nadag-example.sld generated

echo "Map: http://127.0.0.1:${PORT:-8090}/"
exec python3 -m http.server --bind 127.0.0.1 "${PORT:-8090}"
