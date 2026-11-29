# NADAG sample

An OGC API - Features service over the NADAG distribution database (ground investigations), meant
to grow into a replacement for
<https://geo.ngu.no/api/features/grunnundersokelser_utvidet/collections>.

## Run

Build jdal once (`mvn -q install -DskipTests` in the root). Put the database settings in a `.env`
file in this directory (ignored by git):

    nadag.distribution.db.url=jdbc:postgresql://<host>:<port>/<database>
    nadag.distribution.db.user=<user>
    nadag.distribution.db.password=<password>

The `.env` file is read from the current directory, so start the server from here:

    cd jdal-nadag-sample
    ../bin/jdal serve --config nadag.json -p 8080

A read only database user is enough.

    http://localhost:8080/collections
    http://localhost:8080/collections/geotekniskborehull/items?bbox=10.39,63.42,10.41,63.43
    http://localhost:8080/collections/geotekniskborehullunders/items?underspkt_fk=<borehole lokalid>
    http://localhost:8080/download?collections=geotekniskborehull&bbox=10.39,63.42,10.41,63.43

## Content

| File | Content |
|---|---|
| `nadag.json` | The API configuration, written by hand. It is to be generated from the NADAG GeoForge model |
| `indexes.sql` | Spatial indexes the database should have |
| `NadagSampleTest` | Runs `nadag.json` against a miniature of the tables; needs `JDAL_TEST_PG` |

## Served so far

| Collection | Table | Geometry |
|---|---|---|
| `geotekniskunders` | `geotekniskunders` | `omrade` |
| `geotekniskborehull` | `geotekniskborehull` | `posisjon` |
| `geotekniskborehullunders` | `geotekniskborehullunders` | `posisjon` |

Features are identified by `lokalid`.

Differences from the current service:

- only three of its collections;
- properties have the column names (`borenr`), not the model names (`boreNr`);
- `kvalitet` is not collected into an object;
- no links between features (`harDokument`, `harTolkning`, `harUndersøkelse`);
- empty properties are written as `null`, not left out;
- the other geometries (`sammensattomrade`, `borehullforlop`) are left out;
- no titles or descriptions of collections and properties.
