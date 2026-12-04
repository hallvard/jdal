# NADAG sample

An OGC API - Features service over the NADAG distribution database (ground investigations), meant
to grow into a replacement for
<https://geo.ngu.no/api/features/grunnundersokelser_utvidet/collections>.

The configuration, `nadag.json`, is **generated** from the GeoForge model of NADAG, which is the
original (see `MODEL.md` for the rules). Do not edit it; change the model or its options.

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

With `expand` a download takes the related features along, nested in GeoJSON (`f=geojson`) or as
tables in GeoPackage:

    http://localhost:8080/download?collections=geotekniskborehull&bbox=10.39,63.42,10.41,63.43&expand=harUndersøkelse.harDokument&f=geojson

`metode` of an investigation leads to all 25 kinds of methods (soundings, samples, ...), and is only
for `expand`. `harUndersøkelse.metode` gives the methods, `harUndersøkelse.metode.*` their data too,
and `**` everything below what is chosen:

    http://localhost:8080/download?collections=geotekniskborehull&bbox=10.400,63.420,10.402,63.421&expand=**&f=geojson

The data are large: a single sounding can have a thousand rows. The sample sets no download limit,
and about 1 km by 1 km in Trondheim, with the data of the methods, was over 100,000 features.

## Boundaries of kommuner and fylker

A download can name an area, `area-name=kommune:5001` or `area-name=fylke:Trøndelag`, when the
configuration lists the boundaries under `areas`. `Boundaries.java` fetches all of them from
Kartverket's API (about half a minute) into `grenser.gpkg`, in EPSG:25833 as the data, with the
layers `kommune` and `fylke`. In this directory, after `mvn -q install -DskipTests` in the root:

    jbang Boundaries.java

Run it again when boundaries or numbers have changed. The file is not kept in git. `nadag.json` does
not have `areas` yet, as the generator does not write it: add this to a copy of the file in this
directory (`*.local.json` is ignored by git) and serve that:

```json
"areas": {
  "kommune": {"location": "grenser.gpkg", "layer": "kommune",
              "id": "kommunenummer", "names": ["kommunenavn", "kommunenavnNorsk"]},
  "fylke":   {"location": "grenser.gpkg", "layer": "fylke",
              "id": "fylkesnummer", "names": ["fylkesnavn"]}
}
```

    http://localhost:8080/download?collections=geotekniskborehull&area-name=kommune:Trondheim

## Generate the configuration

The generator is `jdal-config-generator` in `geoforge-dsl`, expected next to this repository (pull
it first; the model is edited elsewhere). In VS Code with the GeoForge extension, **Generate... >
jdal configuration** on `nadag.geoforge` writes `generated-sources/nadag.jdal.json` next to the
model. To write this sample's file, from `geoforge-dsl/java-gen`:

    mvn -q package -DskipTests -pl model,db-schema-generator,jdal-config-generator
    java -cp 'jdal-config-generator/target/*:jdal-config-generator/target/libs/*' \
        no.geoforge.jdalconfig.JdalConfigGeneratorMain ../dsl/examples/nadag/nadag.geoforge.json \
        --output ../../jdal/jdal-nadag-sample/nadag.json

What the model cannot say is next to the model: `db-options.json` (how it maps to the database) and
`jdal-options.json` (title, CRS, limits, the source and the types to serve). What the model asks for
but the configuration leaves out is printed as `NOTE:` lines. A test of the generator fails when
`nadag.json` is not what the model gives.

## Content

| File | Content |
|---|---|
| `nadag.json` | The configuration of the service, generated |
| `MODEL.md` | The rules that the translation follows, and the tags the model uses |
| `Boundaries.java` | Writes `grenser.gpkg`, the boundaries of kommuner and fylker |
| `indexes.sql` | Spatial indexes the database should have |
| `nadag-distribusjonsdb.sql` | The schema of the database (a dump, no rows) |
| `NadagSampleTest` | Runs `nadag.json` against the tables of the dump; needs `JDAL_TEST_PG` |

## Served

53 collections: a collection for each concrete feature type (35) and for each datatype that a
feature has many of (18 tables of observation data). Collections are named as their tables,
properties as the model names them (`boreNr`), and values of datatypes are objects
(`identifikasjon`, `kvalitet`). Features are identified by `lokalid`, observation data and
documents by `objid`.

Links have the names of the model's relations. Investigations and boreholes are linked through the
table `undersomr_underspkt`, which is not served:

    http://localhost:8080/collections/geotekniskborehull/items?undersOmr=<investigation lokalid>
    http://localhost:8080/collections/geotekniskunders/items?undersPkt=<borehole lokalid>

The current service instead follows investigation to boreholes by `opprinneligGeotekniskUndersID`,
which does not agree with the table for all boreholes.

Differences from the current service:

- 22 of the collections are empty tables, and the service has 27 fewer collections than the
  database has tables;
- a link is an object (`"harDokument": {"title": ..., "href": ...}`), not two properties
  (`harDokument.title`, `harDokument.href`), as other nested values;
- boreholes link back to their investigation (`undersOmr`), and the collections of observation data
  link to what they belong to;
- no links to collections that are not served, or to a type with several concrete subtypes
  (`metode`);
- the foreign key columns (`tilhorergu_fk`) are properties, as links by field need them;
- empty properties are written as `null`, not left out;
- the other geometries (`sammensattomrade`, `borehullforlop`) are left out;
- many values of a code list (`gjennomboretMedium`) are not served;
- collections have the titles and descriptions of the model, in Norwegian only.
