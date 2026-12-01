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
| `geotekniskfeltunders` | `geotekniskfeltunders` | `posisjon` |
| `geoteknisktolketpunkt` | `geoteknisktolketpunkt` | `posisjon` |
| `geotekniskdokument` | `geotekniskdokument` | none |

Features are identified by `lokalid`, documents by `objid`.

Links have the names of the model's relations, between these collections. Investigations and
boreholes are linked through the table `undersomr_underspkt`, which is not served:

    http://localhost:8080/collections/geotekniskborehull/items?undersOmr=<investigation lokalid>
    http://localhost:8080/collections/geotekniskunders/items?undersPkt=<borehole lokalid>

The current service instead follows investigation to boreholes by `opprinneligGeotekniskUndersID`,
which does not agree with the table for all boreholes.

Differences from the current service:

- only six of its collections;
- properties have the column names (`borenr`), not the model names (`boreNr`);
- `kvalitet` is not collected into an object;
- a link is an object (`"harDokument": {"title": ..., "href": ...}`), not two properties
  (`harDokument.title`, `harDokument.href`), as other nested values;
- boreholes link back to their investigation (`undersOmr`);
- no links to collections that are not served (`harObservasjon`, `metode`, `harTolketLag`);
- empty properties are written as `null`, not left out;
- the other geometries (`sammensattomrade`, `borehullforlop`) are left out;
- no titles or descriptions of collections and properties.
