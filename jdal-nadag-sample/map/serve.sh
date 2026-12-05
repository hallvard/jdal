#!/bin/sh
# Serves the sample with map views: nadag.json (which is generated) with styles (NGU's look and a
# made up example) and Kartverket's background added, written to nadag-map.json. Extra arguments go to 'jdal serve'.
#   map/serve.sh -p 8089
# Then http://127.0.0.1:8089/collections/geotekniskborehull/items?f=html
set -e
cd "$(dirname "$0")/.."
python3 - <<'PY'
import json

config = json.load(open("nadag.json", encoding="utf-8"))
for name in ("geotekniskborehull", "geotekniskunders"):
    collection = config.setdefault("collections", {}).setdefault(name, {})
    collection["styles"] = {"ngu": f"map/ngu/{name}.json", "eksempel": "map/nadag-example.sld"}
config["background"] = {
    "url": "https://cache.kartverket.no/v1/wmts/1.0.0/topo/default/webmercator/{z}/{y}/{x}.png",
    "attribution": "© Kartverket, © NGU",
}
json.dump(config, open("nadag-map.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
PY
exec ../bin/jdal serve --config nadag-map.json "$@"
