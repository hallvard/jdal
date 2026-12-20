---
name: jdal
description: How to use jdal, the pure-Java vector geodata library and CLI (a Java port of GDAL/OGR's vector side). Use when someone asks how to read, inspect, convert, reproject, filter, query or write geodata (GeoPackage, PostGIS, GeoJSON, shapefile, CSV, GML, WFS, OGC API Features, /vsi virtual files), or serve it as OGC API Features, with the jdal command line or with the Java API, or when a jdal command or call fails.
---

# Using jdal

jdal reads and writes vector data. The command line (`jdal`) covers the common
ogr2ogr/ogrinfo jobs; everything else is a few lines of Java. When someone describes a problem,
find the closest recipe below, give the exact command or code, and say which part is an
assumption (file names, CRS, layer names). If the CLI lacks an option (see "Not in the CLI"),
say so and give the API version instead of inventing a flag.

Status, gaps and design notes: `docs/FEASIBILITY.md` (section 11, the status table),
`docs/VSI-DESIGN.md`. Examples below are run as tests in
`jdal-cli/src/test/java/dev/jdal/cli/ApiGuideTest.java`; keep the two in step.

## 1. Command line

The examples use the command `jdal`. How to get it:

- **jbang** (any machine): `jbang app install --name jdal jdal@hallvard/jdal` (once, after
  `jbang trust add https://github.com/hallvard/`); update with `jbang --fresh jdal@hallvard/jdal drivers`.
  Without installing: `jbang jdal@hallvard/jdal info FILE`.
- **a checkout**: `mvn -q package -DskipTests`, then `bin/jdal` is the same command.
- **the jar**: `java -jar jdal.jar ...` (from the GitHub release).

```
jdal drivers            # what is available (rw = can write, ro = read only)
jdal info FILE          # layers; -s summary of each layer; -a every feature
                        # --oo KEY=VALUE: open options, e.g. to preview how a file is read
jdal convert [options] SRC DST [LAYER...]
jdal serve [options] SRC [LAYER...]    # OGC API - Features service, see "serve"
jdal serve --config api.json           # layers from several sources
jdal style [options] SRC [DST]         # convert a style sheet, draw its legend, see "style"
jdal skill              # prints this guide; --install puts it where coding agents find it
jdal                    # interactive mode: type  info ...  convert ...  drivers  exit  (Tab completes)
```

In the interactive mode there is no shell: a leading `~` is expanded by jdal, but `$HOME`, `*.shp`
and other shell syntax are not, and relative paths are relative to the directory where jdal was
started. Quote paths with spaces (`info -s "my data.gpkg"`) or escape the space.

`jdal` with arguments runs that one command and exits (exit code 2 for bad options, 1 for
failures such as an unreadable file; messages start with `ERROR:`). Without arguments, or with `-i`,
it opens the interactive mode, where commands are typed without the `jdal` prefix.

### convert options (like ogr2ogr)

| option | meaning |
|---|---|
| `-f`, `--format NAME` | output driver (default: guessed from the extension: `.gpkg`, `.geojson`/`.json`, `.csv`, `.shp`/`.dbf`; `PG:` for PostGIS) |
| `--t_srs CRS` | reproject to `EPSG:25833`, a PROJ string or WKT |
| `--s_srs CRS` | use this CRS for the source (when it has none or the wrong one) |
| `--nln NAME` | name of the output layer |
| `--spat minx,miny,maxx,maxy` | keep features whose envelope intersects the box (source CRS) |
| `--spat_wkt WKT` | keep features that intersect this geometry exactly (source CRS), e.g. `"POLYGON((...))"` |
| `--lco KEY=VALUE` | layer creation option, repeatable |
| `--dsco KEY=VALUE` | dataset creation option, repeatable |
| `--oo KEY=VALUE` | open option for the source, repeatable |
| `--append` | add to DST if it exists, instead of replacing it (see `create` below) |
| `LAYER...` | after SRC DST: copy only these layers |

An existing destination file is replaced (without `--append`). Unknown option names and invalid values give a
`Warning:` before the copy starts; a malformed `KEY=VALUE`, CRS or box is an error.

### create: empty layers from a schema, then load them

```
jdal create schema.json data.gpkg
jdal convert --append --nln samples --oo X_POSSIBLE_NAMES=lon --oo Y_POSSIBLE_NAMES=lat book.xlsx data.gpkg
```

`schema.json` says what the tables are, so that they are not whatever a source happened to contain:

```json
{"codelists": {"Medium": {"M": "Mineral soil", "O": "Organic soil"}},
 "layers": {"samples": {
   "description": "Soil samples", "id": "sample_id",
   "geometry": {"type": "Point", "crs": "EPSG:4326"},
   "fields": {
     "name": {"type": "String", "required": true, "description": "Name of the sample"},
     "pop": "Integer",
     "medium": {"type": "String", "codelist": "Medium", "title": "Medium"}}}}}
```

- A field is a type (`Integer`, `Integer64`, `Real`, `String`, `Date`, `DateTime`, `Time`, `Binary`,
  list types such as `StringList`), or an object with `type` and any of `required` (NOT NULL),
  `unique`, `default` (SQL text), `width`, `subtype` (`Boolean`, `JSON`, ...), `title`, `description`
  and `codelist`. A layer without `geometry` is a table of values; `id` names the key column.
- GeoPackage gets the types, constraints, the R-tree index, the layer's description, and the fields'
  titles, descriptions and codelists (as `gpkg_data_columns`, shown in QGIS and by the server).
- `convert --append` puts the features of the source into the layer of the same name, field by field
  **by name**: a source field that the layer lacks is reported and left out, a layer field that the
  source lacks stays empty. Coordinates go to the layer's CRS, and keys are the layer's own. Loading
  twice adds the features twice. A constraint that fails (a required field with no value) is an
  error, but what was written before it stays: load into a new file and replace the old one when it
  works.

### serve: publish a source as OGC API - Features

```
jdal serve data.gpkg                          # http://127.0.0.1:8080/collections, Ctrl-C stops
jdal serve -p 9000 data.gpkg roads buildings  # another port, only two layers
jdal serve --a_srs EPSG:25833 roads.shp       # the data has no .prj
jdal serve "PG:host=localhost dbname=gis user=me password=secret"
```

Any source that jdal opens can be served (every layer is a collection). Read only; OGC API -
Features Part 1 (core), Part 2 (CRS) and the queryables of Part 3, with GeoJSON.

`items` takes:

- `limit` (default 10, at most 10000), `offset`
- `bbox`, and `bbox-crs` to say which CRS it is in (default CRS84)
- `crs` for the output (default CRS84, longitude/latitude); also on a single feature. Offered:
  CRS84, EPSG 4326 and 3857, the data's own (`storageCrs`) and what `--crs` adds, written as
  `http://www.opengis.net/def/crs/EPSG/0/25833`. These follow the EPSG axis order: **4326 is
  latitude first**, CRS84 is longitude first.
- `datetime` (the first date field)
- a field name for equality, e.g. `items?name=Oslo&pop=700000` (all must hold; texts match exactly, case
  included, unlike `--where`)

`/collections/{id}/queryables` lists (as JSON Schema) the fields that work as parameters, which is
every field except lists, binary and names of other parameters, plus the geometry (use `bbox`).

A PostGIS table with several geometry columns has the first by name as its geometry; a mapping
chooses another (`"layers": {"veg": {"geometry": "posisjon"}}`), and the others are left out.

PostGIS takes GDAL's open options `USER`, `PASSWORD` and `ACTIVE_SCHEMA`, e.g. with a `jdbc:` URL. jdal's `FID_AS_FIELD=YES`
also lists an integer primary key as a field (GDAL leaves it out, as it is the fid), for reading: a
mapping can then name it, e.g. `"fields": {"bronnnr": "brønnNr"}`.

A feature's id, in `items/{id}`, is the source's fid, unless the layer has an **id field**: a text
or UUID primary key in PostGIS, or what a mapping names (`"layers": {"veg": {"id": "lokalid"}}`,
e.g. for a view or a file). The field's value is then the id, compared exactly (case included), and
it should be unique and indexed. `id` is given by the source's name of the field; the field stays a
property. Java: `Layer.idField()`, `Layer.featureByValue(field, value)`.

No CQL2 `filter`, comparisons other than equality, or HTML. Other parameters give 400.

| option | meaning |
|---|---|
| `-p`, `--port N` | port (default 8080) |
| `--host ADDRESS` | listen address; the default `127.0.0.1` is this machine only, `0.0.0.0` is everybody (there is no authentication) |
| `--base-url URL` | public URL for links, behind a proxy |
| `--cors` | let web pages from any origin read the data |
| `--a_srs CRS` | CRS of the data, overriding the source |
| `--crs EPSG:n` | also offer this CRS to clients (repeatable) |
| `--title TEXT`, `--oo KEY=VALUE` | service title, open option for the source |

Downloads (not part of OGC API): `/download` gives the features of several collections within an
area as one GeoPackage, or as GeoJSON with `f=geojson`. Features that cross the boundary are included
whole.

```
curl -o data.gpkg "http://127.0.0.1:8080/download?collections=roads,buildings&bbox=10,59,11,60"
curl -o data.gpkg -H "Content-Type: application/json" http://127.0.0.1:8080/download -d '{
  "collections": ["roads"],
  "area": {"type": "Polygon", "coordinates": [[[10,59],[11,59],[11,60],[10,59]]]},
  "crs": "http://www.opengis.net/def/crs/EPSG/0/25833"}'
```

`bbox` and `area` (GeoJSON Polygon or MultiPolygon) are longitude/latitude unless `bbox-crs` or
`area-crs` says otherwise; `crs` reprojects the copy, which otherwise keeps each layer's CRS. Without
`collections` all are taken (with an area: those with geometry), without an area everything. GeoJSON is
one feature collection, each feature with a member `collection`, in CRS84 unless `crs` is given. A
download is written to a file as the features are read, so any size can be taken; `--download-limit N`
refuses one of more than N features (default and -1: no limit; 0 turns downloads off; Java:
`ServerOptions.withDownloadLimit`). `--mapping` applies: hidden fields are not in the file, and
objects are flattened to `property_member` in a GeoPackage.

A detailed area, such as a county boundary, can be simplified for the query: `--area-simplification N`
(config `areaSimplification`, Java `withAreaSimplification`) asks the store with an outer hull of the
area, which covers all of it, and tests each feature it returns against the area itself. The result is
therefore the same; only the query changes. Below 1, N is the fraction of the vertices to keep (0.2);
above 1, the number of vertices to aim at (500), which leaves smaller areas as they are. 0, 1 or no
setting sends the area as it is. An area that is not a valid polygon is never simplified. PostGIS
gains little from it (a few hundred ms per table for a county of 10,000 vertices), so leave it unset
unless the store struggles. The limit of 10,000 vertices in `area` applies in any case.

Instead of `bbox` or `area`, `area-name` names areas that the configuration knows, such as
municipalities: `?area-name=kommune:5001`, `?area-name=kommune:Trondheim,fylke:46`, or in a POST body
`"area-name": ["kommune:Deatnu"]`. What follows the type is the area's number, or else one of its
names, ignoring case. Several give what is in any of them. A name that several areas share is refused
with their numbers. The areas are layers of polygons, from any source that jdal reads:

```json
"areas": {
  "kommune": {"location": "grenser.gpkg", "layer": "kommune",
              "id": "kommunenummer", "names": ["kommunenavn", "kommunenavnNorsk"]},
  "fylke":   {"location": "grenser.gpkg", "layer": "fylke",
              "id": "fylkesnummer", "names": ["fylkesnavn"]}
}
```

`id` and `names` are fields of the layer; `layer` can be left out if the source has only one;
`location`, `options` and `mapping` are as for a source (below). Features with the same number are
parts of one area. The layers need a CRS and are checked when the server starts, and are read again
for each download. The limit of vertices does not apply to named areas. Java:
`ServerOptions.withAreas` with `AreaDefinition`.

`expand` takes the related features along, following the links of the configuration (see below),
so that a whole structure comes in one request. It is a list of paths of link names, separated by
dots; at most 8 links in a path:

```
curl -o data.gpkg  "http://127.0.0.1:8080/download?collections=areas&expand=holes.surveys,documents"
curl -o data.geojson "http://127.0.0.1:8080/download?collections=areas&expand=holes.surveys&f=geojson"
```

A name is followed from every feature reached that has such a link, so `methods.data` takes the
`data` of each kind of method that has it. `*` stands for all child links (`"child": true`), as in
`methods.*`; `**`, only at the end of a path, for all child links all the way down, so `expand=**`
takes the whole structure. `**` is refused if child links lead in a circle.

(in a POST body: `"expand": ["holes.surveys", "documents"], "f": "geojson"`). The area restricts the
chosen collections only; related features come wherever they are. In GeoPackage each feature is
written once, in the table of its collection, with the tables of pairs that links went through. In
GeoJSON the related features are nested in the property named after the link: an array, or for a
link by a `field` one feature or `null`; a feature that several lead to is repeated. Links that are
not expanded stay `{"title", "href"}`. A structure is never cut: with a download limit (which counts
every occurrence in GeoJSON), a download that does not fit fails. The chosen features are expanded in
batches, so memory follows what a batch leads to, not the whole download. `expand` is for `/download`,
not for `items`.

Performance: PostGIS and GeoPackage preselect rows in the database for bbox (PostGIS) and
property filters (see "Attribute filters in databases"); file formats are read and filtered per
request.

Concurrency: `jdal serve` opens the source as often as requests need it, at most `--connections`
(default 8; database connections for PostGIS), so requests run side by side; at most 2 downloads are
written at once, further ones get status 503 with `Retry-After`. A lost database connection is
replaced. Each open of a file source reads it again, so for a large GeoJSON file give
`--connections 1` or convert it to GeoPackage first.

Stand-alone from Java: `FeatureServer.start(() -> Jdal.open(url), ServerOptions.defaults())` in
`jdal-server-oapif` (`withConnections`, `withConcurrentDownloads`); with `start(dataset, ...)` the
one dataset is yours and requests take turns reading it.

#### Maps: pictures, legends and the HTML view

```
http://127.0.0.1:8080/collections/roads/items?f=html                # zoomable map in the browser
http://127.0.0.1:8080/collections/roads/items?f=svg&bbox=10,59,11,60&width=1200
http://127.0.0.1:8080/collections/roads/items/17?f=svg              # one feature
http://127.0.0.1:8080/collections/roads/legend                      # SVG
http://127.0.0.1:8080/map?collections=areas,roads                   # several, the lowest first
```

- `f=svg` draws the features in Web Mercator. It takes `bbox`, `bbox-crs`, `datetime` and field
  filters as `items` does, `width` in pixels (default 800, at most 4096; the height follows the
  box), `style`, and `limit` (default and most 10000). There are no pages: `data-truncated="true"`
  on the `<svg>` says that not everything is drawn. Each feature's group has `data-id`.
- `f=html` is a Leaflet map with those pictures over a background, a legend, and a click for
  properties. `bbox` sets where it starts; field filters apply to what it shows. Ask for it with
  `f=html`: a browser's `Accept` header does not select it.
- `/map` is one map of several collections, each a layer with its own switch, style choice and
  legend. Without `collections` it shows those with configured styles, ordered by what their first
  style draws: fills lowest, then lines, then symbols. It takes `bbox`, but no field filters.
- Styles come from a configuration file (below); without one a plain style is used. Relative paths
  start from the file's directory:

```json
{"sources": [{"location": "roads.gpkg"}],
 "collections": {"roads": {"styles": {"standard": "roads.sld", "night": "roads-night.json"}}},
 "background": {"url": "https://host/{z}/{x}/{y}.png", "attribution": "© whoever"}}
```

The first style is the default; SLD and MapLibre files both work, and their layer name must be the
collection's (unless the style has only one layer). Scale limits (SLD) and `minzoom`/`maxzoom`
(MapLibre, one less than the map's zoom) hide features in pictures; scales are those of Web
Mercator, as in GeoServer. The background is OpenStreetMap unless
configured (mind its tile usage policy), and `"background": false` leaves it out. Labels may
overlap, and line offsets are not drawn.

### Layers from several sources: a configuration file

`jdal serve --config api.json` serves one API with layers from several sources:

```json
{"title": "Roads and stations",
 "crs": ["EPSG:25833"],
 "downloadLimit": 50000,
 "sources": [
   {"location": "PG:host=db dbname=gis user=reader password=${PGPASSWORD}",
    "layers": ["veg"],
    "mapping": {"layers": {"veg": {"name": "roads"}}}},
   {"location": "stations.xlsx",
    "options": {"X_POSSIBLE_NAMES": "lon", "Y_POSSIBLE_NAMES": "lat"},
    "mapping": "stations-mapping.json"}
 ]}
```

- A source has a `location` (what `jdal info` takes) and optionally `options` (as `--oo`), `layers`
  (the source's names of those to take; all without it), `optional` (see below) and `mapping` (see `--mapping`: the same
  JSON inline, or the path of a mapping file).
- `${NAME}` in a location or option value is the setting `NAME` (system property, environment,
  `.env`), so the file holds no passwords. A setting that is not set is an error.
- Relative file names start from the configuration file's directory.
- Two layers with the same name are an error: rename one with a mapping.
- Besides `sources`: `background` (maps, above), `title`, `crs`, `baseUrl`, `downloadLimit`, `connections`,
  `concurrentDownloads`, `areaSimplification`, `areas` (above) and `collections` (below). `--title`, `--crs`, `--base-url`, `--download-limit`, `--area-simplification` and `--connections`
  win over the file; `--port`, `--host` and `--cors` are only on the command line. `SRC`, `--oo`,
  `--mapping` and `--a_srs` cannot be combined with `--config`.
- `/download` covers these layers, in one file.

A source that fails affects only its own layers:

- At start every source must open (the error names its number), unless it has `"optional": true`.
  An optional source that cannot be opened is left out with a warning, and its layers are not served
  until a restart.
- Later, its layers answer status 503 with `Retry-After`, and so does a `/download` that includes
  one (the message names the layer); other layers work as before. The source is tried again, at most
  every 10 seconds, and comes back by itself. Collections and schemas are described meanwhile.
- A web service that opens but then fails when read gives status 500 for its layers.

Every connection of the API opens all sources: mind `connections` with several databases or web
services. The data's CRS cannot be overridden per source (an Excel source has the `SRS` option).

From Java: `ApiConfig.read("api.json").open()` gives a `FeatureApi`; `ApiConfig.parse(json)` takes
the text, with relative names from the current directory.

#### What the API says of each collection

`collections`, by collection id, holds what is about a collection and not about its source: its
words, and its links to other collections. Everything in it is optional.

```json
"collections": {
  "areas": {"title": "Areas", "description": "Where we survey",
            "properties": {"name": {"title": "Name", "description": "Its name"}},
            "links": {"holes": {"to": "holes", "description": "The holes of the area",
                                "through": {"table": "pairs", "from": "area", "to": "hole"}},
                      "documents": {"to": "documents", "inverseField": "area"}}},
  "holes": {"links": {"areas": {"to": "areas",
                                "through": {"table": "pairs", "from": "hole", "to": "area"}}}},
  "surveys": {"links": {"hole": {"to": "holes", "field": "hole"}}}
}
```

**Words.** The collection list, the collection, its schema and its queryables use `title` and
`description`; without a title a collection is called by its id and a property by its name. A
property is named as items give it: a field, an embedded object, the geometry or a link. Members of
embedded objects have no descriptions yet. A description of a collection or property that is not
there is left out with a warning.

**Links.** The property name is the key. Each link has `to` (the other collection), optionally
`"child": true` (what it leads to is part of the feature; the wildcards of `expand` follow these) and
one of:

- `field`: a field here holds the other feature's id. The link is `holes/items/{value}`, and is left
  out when the field is empty.
- `inverseField`: a field there holds this feature's id. The link is `documents/items?area={id}`.
- `through`: a table pairs the ids (`from` is the column with this feature's id, `to` the other's).
  The link is `holes/items?areas={id}`: the parameter has the name of the link back, which `holes`
  must declare through the same table. The table must be among the sources' `layers`; it is not
  served. This kind needs an id field (a text key, or `id` in a mapping).

With `inverseField`, `to` can be a list of collections that all have the field, such as the kinds of
an abstract type: `"methods": {"to": ["soundings", "samples"], "inverseField": "borehole"}`.
Expanding it asks each of them and gives their features in one list, each with its `collection`.
Items and schemas do not have such a link.

Items give a link as a property, `"holes": {"title": "holes", "href": "..."}`; `title` in the
definition replaces the title, and `description` describes the property. Links to many are given
without looking whether anything is there. Names are those the API serves (after mappings); the
columns of a `through` table are the table's. A link to a collection or table that is not there is
left out with a warning; an unknown field is an error. A `/download` as GeoPackage has no links (see
`expand` for related features).

### In your own web application

`FeatureApi` is the service without a web server: `new FeatureApi(() -> Jdal.open(url), options)`
(or with a mapping, `() -> mapping.apply(Jdal.open(url))`; or for several sources, `ApiConfig`, see
above), then
`handle(new ApiRequest(method, path, query, baseUrl, body))` returns status, headers and a body to
write (close the response: a download is a temporary file). `path` is relative to where you mount
it, still percent encoded. CORS, authentication and compression are the host's.

In a Jakarta REST application, e.g. Quarkus (tried with 3.40 and 4.0 and `quarkus-rest`), add
`dev.jdal:jdal-server-oapif-jaxrs` and the driver of your source (`jdal-driver-postgis`; GeoPackage
comes along, for downloads), and run with `--enable-native-access=ALL-UNNAMED` on Java 26 or later:

```java
@ApplicationScoped
public class Features {
  @Produces @Singleton
  FeatureApi api() {
    return new FeatureApi(                     // behind a proxy: .withBaseUrl(...)
        () -> Jdal.open("PG:host=db dbname=map user=reader password=..."),
        ServerOptions.defaults().withConnections(8));
  }

  void close(@Disposes FeatureApi api) {
    api.close();
  }
}

@Path("/map/features")                    // where the API is
public class MapFeatures extends FeatureApiResource {
  @Inject FeatureApi api;

  @Override
  protected FeatureApi api() {
    return api;
  }
}
```

The connections are jdal's own, opened from the connection string, not those of the application's
data source.

### Renaming layers and fields, selecting fields: `--mapping`

`info`, `convert` and `serve` take `--mapping FILE`, a JSON file keyed by the source's names:

```json
{"layers": {"veg": {"name": "roads", "fields": {"vnavn": "name", "vkat": "category"},
                    "drop": ["internal_note"]},
            "bru": {"keep": ["navn", "lengde"]}}}
```

```
jdal convert --mapping names.json vegnett.gpkg roads.geojson roads   # layers are named as mapped
jdal serve --mapping names.json vegnett.gpkg                         # collection "roads"
```

A layer may have `drop`, the fields to leave out, or `keep`, the only fields to include, not both.
With `drop`, a column added to the source later is included; with `keep` it is not, so use `keep`
when publishing data with sensitive columns. Fields left out are not output, and filters, SQL and
the server's queryables cannot use them. Both list source names; the fields stay in the source's
order, and geometries are not affected. Layers and fields not mentioned are otherwise kept (a layer
without an entry has all its fields). Layer arguments and filters use the new names. Source names
match ignoring case; naming a layer or field that does not exist, two things getting the same name, a field both renamed
and left out, both `keep` and `drop`,
or an unknown member in the file is an error. The renamed view is read only.

From Java (`jdal-mapping`): `Mapping.read("names.json").apply(dataset)`, or `Mapping.parse(json)`;
closing the view closes the dataset.

#### Codelists

```json
{"codelists": {"Vegkategori": {"E": "Europaveg", "R": "Riksveg"}, "Felt": [2, 4]},
 "layers": {"veg": {"codelists": {"vkat": "Vegkategori", "felt": "Felt"}}}}
```

A codelist is a list of codes, or an object with the label of each (or null). A layer says which
source fields use which; a datatype member can have a codelist as its type (`{"name": "navnerom",
"type": "Navnerom"}`). Codelists describe the data: values are neither changed nor checked, but the
codes must fit the field's type. They appear in `jdal info` (`domain name=`), are stored in
GeoPackage as GDAL stores coded domains (so downloads carry them; PostGIS and the other formats do
not keep them), and the server publishes them.

The server describes each collection's features at `/collections/{id}/schema` (JSON Schema, after
the draft of OGC API - Features Part 5): types, the id and geometry, datatypes once under `$defs`,
codelists as `enum` (with `oneOf` titles), and `null` allowed where a value may be missing. The
queryables have the codes too.

#### Provided fields

```json
{"layers": {"cities": {"provide": {
    "label": {"template": "{name} ({pop})"},
    "slug": {"template": "{name:lower:url}"}}}}}
```

A layer can have text fields that the source does not, whose values a provider makes; the entry names
the provider and gives its argument. `template` puts fields of the same feature into a text:
`{name}` is the field (by the source's name, also one that `keep` leaves out), `{name:lower:url}`
changes the value (`lower`, `upper`, `url` for percent-encoding), and `{{` and `}}` are braces. If a
field is missing, so is the value. The new fields come last, are read only, and can be used in
filters, SQL and the server's queryables like any other. A provider that does not exist, a field or
modifier that is not found, or a name that is already in use is an error when the layer is opened.
Providers and modifiers are found with `ServiceLoader` (`ValueProvider`, `TemplateModifier`).

To change how a stored text is served, give a provided field the name of the source field: it takes
the field's place (same position), and its template reads the stored value.
`"convert": {"name": "upper"}` is the short form (`"unbrace:lower"` chains modifiers; the field must
be text), and `unbrace` takes `{...}` off an identifier that is stored with braces. A filter or
lookup (`?name=ALTA` on the server) goes to the source as the stored values that can give it when
every modifier can tell (`unbrace`, `url`); otherwise jdal reads and checks every feature.

#### Collecting fields into objects (datatypes)

```json
{"datatypes": {"Identifikasjon": ["lokalId", "navnerom", "versjonId"]},
 "layers": {"veg": {"collect": {
     "identifikasjon": {"type": "Identifikasjon", "prefix": "ident_"}}}}}
```

The columns `ident_lokalId`, `ident_navnerom` and `ident_versjonId` become one property
`identifikasjon`. A member's source field is prefix + member (default prefix: property and `_`),
matched ignoring case; `"from": {"lokalId": "lokalid", "navnerom": "ns"}` names fields that do not
follow the pattern. Without `type`, `from` defines the members. A datatype member can itself be a
datatype (`{"name": "pos", "type": "Posisjon"}`; the field is then `prefix_pos_x`, and `from` uses
`pos.x`).

- GeoJSON output and the server nest the members; an object with no values is `null`.
- Other formats get flat fields called property + `_` + member (`identifikasjon_lokalId`).
- In filters, SQL and server parameters the member is called `property.member`; quote it in filters:
  `"identifikasjon.lokalId" = 'abc'`, `/collections/veg/items?identifikasjon.lokalId=abc`.

Where nested values come in again (nested GeoJSON, a JSON column), a field holding the object as
JSON can be taken as the datatype, or split into fields:

```json
{"datatypes": {"Identifikasjon": ["lokalId", "navnerom", "versjonId"]},
 "layers": {"veg": {"nested": {"identifikasjon": "Identifikasjon"}}}}
```

```json
{"datatypes": {"Identifikasjon": ["lokalId", "navnerom", "versjonId"]},
 "layers": {"veg": {"flatten": {
     "identifikasjon": {"type": "Identifikasjon", "prefix": "ident_"}}}}}
```

`nested` keeps it an object (as after `collect`: nested output, `identifikasjon.lokalId` in filters);
`flatten` makes plain fields prefix + member (default prefix: field and `_`), the reverse of
`collect` with the same prefix. Members are strings unless the datatype says otherwise:
`{"name": "versjonId", "type": "Integer"}` (also `Integer64`, `Real`, `Boolean`, `Date`, `Time`,
`DateTime`, `StringList`, `IntegerList`, `RealList`, or another datatype). A missing member is null,
a member the datatype does not have is left out, and a value that does not fit its type is an error.
Filters on these members are evaluated by jdal, not by the source.

### Recipes

```
jdal info -s data.gpkg                                  # what is in this file
jdal info -a data.shp | head -40                         # look at features
jdal convert in.shp out.gpkg                             # format from the extension
jdal convert -f GeoJSON in.gpkg out.json
jdal convert --s_srs EPSG:32633 --t_srs EPSG:4326 in.shp out.geojson
jdal convert in.gpkg out.gpkg roads buildings            # only two layers
jdal convert --nln places in.geojson out.gpkg
jdal convert --spat 500000,6600000,600000,6700000 in.gpkg out.gpkg
jdal convert --spat_wkt "POLYGON((10 59,11 59,11 60,10 60,10 59))" in.geojson out.gpkg
jdal convert --lco GEOMETRY=AS_WKT in.shp out.csv       # geometry as a WKT column
jdal convert --lco GEOMETRY=AS_XY --lco CREATE_CSVT=YES in.shp out.csv
jdal convert --lco ENCODING=UTF-8 in.gpkg out.shp
jdal convert --lco FID=id --lco GEOMETRY_NAME=shape in.shp out.gpkg
jdal convert in.gpkg "PG:host=localhost dbname=gis user=me password=secret" --lco OVERWRITE=YES
jdal info "PG:host=localhost dbname=gis user=me password=secret"
jdal info "WFS:https://server/wfs"                       # layers = feature types
jdal convert "WFS:https://server/wfs" out.gpkg ns:roads  # one feature type
jdal convert --oo PAGING_ALLOWED=YES --oo PAGE_SIZE=500 "WFS:https://server/wfs" out.gpkg ns:roads
jdal info "OAPIF:https://server/ogcapi"                  # layers = collections
jdal convert --oo PAGE_SIZE=200 "OAPIF:https://server/ogcapi/collections/roads" out.gpkg
jdal info CSV:/vsigzip//data/big.csv.gz                  # gzip, zip, http: see section 3
jdal info /vsizip//data/archive.zip
jdal convert /vsizip//data/archive.zip/roads.shp out.gpkg
jdal info /vsicurl/https://example.org/data.geojson
```

### style: convert style sheets and draw legends

```
jdal style roads.sld roads.json                  # SLD -> MapLibre style JSON
jdal style roads.sld legend.svg                  # legend (SVG), chosen by the extension
jdal style --data roads.gpkg --latitude 63 --source "https://host/collections/{layer}/items?f=json" \
    --legend legend.svg roads.sld roads.json
```

Reads SLD 1.0, SE 1.1 and MapLibre style JSON (so `jdal style style.json legend.svg` draws the
legend of a MapLibre style; hidden and background layers are left out); writes MapLibre style JSON or an SVG legend (`-f maplibre|legend`;
without DST the result is printed). What could not be converted is printed as `Warning:` lines:
read them. `--data` gives the layers' field types (layers are matched by name) and reports fields
the style uses that the data lacks. `--latitude` matters for scale limits, which become zoom
levels. `--scale N` draws the legend of what is shown at 1:N. Symbols other than circles, and
hatching, are SVG images in the style's metadata: the client must add them with `jdal-images.js`
(in the `jdal-styling-maplibre` jar).

### Drivers and their options

| driver | open | create |
|---|---|---|
| `GPKG` (`.gpkg`) | | layer: `FID`, `GEOMETRY_NAME`, `IDENTIFIER`, `SPATIAL_INDEX=YES/NO` |
| `PostgreSQL` (`PG:...`) | | layer: `OVERWRITE`, `LAUNDER`, `FID`, `GEOMETRY_NAME`, `SPATIAL_INDEX=GIST/NONE` |
| `GeoJSON` | | none |
| `ESRI Shapefile` (file or directory) | `PROMOTE_TO_MULTI` | layer: `SHPT`, `ENCODING`, `OVERWRITE`, `PROMOTE_TO_MULTI` |
| `CSV` (`CSV:path` forces it) | `AUTODETECT_TYPE`, `AUTODETECT_WIDTH`, `AUTODETECT_SIZE_LIMIT`, `HEADERS`, `SEPARATOR`, `MERGE_SEPARATOR`, `QUOTED_FIELDS_AS_STRING`, `KEEP_GEOM_COLUMNS`, `X/Y/Z_POSSIBLE_NAMES`, `GEOM_POSSIBLE_NAMES` | layer: `GEOMETRY` (NONE, AS_WKT, AS_XY, AS_XYZ, AS_YX), `SEPARATOR`, `STRING_QUOTING`, `CREATE_CSVT`, `WRITE_BOM`, `HEADER`, `LINEFORMAT` |
| `XLSX` (`.xlsx`, `.xlsm`, `XLSX:path`; reads and creates, no update) | `HEADERS=FORCE/DISABLE/AUTO`, `FIELD_TYPES=STRING/AUTO`, `X/Y/Z_POSSIBLE_NAMES`, `GEOM_POSSIBLE_NAMES`, `KEEP_GEOM_COLUMNS`, `SRS` | `GEOMETRY=NONE/AS_WKT/AS_XY/AS_XYZ/AS_YX` |
| `GML` (read only) | `EXPOSE_GML_ID`, `EXPOSE_FID`, `USE_SCHEMA` | |
| `WFS` (`WFS:url`, read only) | `VERSION`, `PAGING_ALLOWED`, `PAGE_SIZE` | |
| `OAPIF` (`OAPIF:url`, read only) | `PAGE_SIZE`, `INITIAL_REQUEST_PAGE_SIZE`, `DATETIME` | |

The same lists are available in code: `Jdal.driver("CSV").orElseThrow().layerCreationOptions()`.
CSV without `--oo AUTODETECT_TYPE=YES` reads every column as text.

Excel: every sheet is a layer without geometry (`jdal convert book.xlsx out.gpkg sheet`). The first
row names the fields when it is all text and the next row is not; otherwise give `HEADERS=FORCE`
(`--oo` on `convert` and `serve`). Types come from the data and cell formats. Feature ids are row
numbers. Formulas give the value that was last saved.

Coordinates become geometry only when the columns are named (case is ignored, `*` matches anything,
several patterns are separated by commas):

```
jdal info -a --oo "X_POSSIBLE_NAMES=Øst*" --oo "Y_POSSIBLE_NAMES=Nord*" --oo SRS=EPSG:25833 book.xlsx
jdal convert --oo X_POSSIBLE_NAMES=lon --oo Y_POSSIBLE_NAMES=lat --oo SRS=EPSG:4326 book.xlsx out.gpkg
jdal serve --oo X_POSSIBLE_NAMES=lon --oo Y_POSSIBLE_NAMES=lat book.xlsx
```

`SRS` is the CRS of the coordinates (a spreadsheet cannot say); X is east or longitude. WKT in a
column: `GEOM_POSSIBLE_NAMES`. The options apply to every sheet; a sheet without such columns gets no
geometry and a warning that lists its columns. Cells with text such as `263000,5` are read with a
decimal comma; other text gives no geometry, with a warning naming the first row. A sheet whose data
are all text has no header unless `HEADERS=FORCE`.

### Not in the CLI (use the API, section 2)

Attribute filters (`-where`), `-limit`, SQL (`-sql`), selecting or renaming fields, forcing a
geometry type, clipping, append/update of an existing destination, a `sql` command, open options
for `info` (only `convert` has `--oo`; to look at a CSV with `AUTODETECT_TYPE` convert it first or
use the API). The CLI has `--spat`/`--spat_wkt` only for space.

### Settings (`GDAL_HTTP_*` and friends)

Options are looked up in Java system properties (`-D...`), then environment variables, then a
`.env` file in the current directory (Properties format, `KEY=value`, `#` comments, backslashes
doubled). Useful ones: `GDAL_HTTP_BEARER`, `GDAL_HTTP_USERPWD=user:password`,
`GDAL_HTTP_HEADERS` (one `Name: value` per line), `GDAL_HTTP_USERAGENT`, `GDAL_HTTP_TIMEOUT`,
`GDAL_HTTP_MAX_RETRY`/`GDAL_HTTP_RETRY_DELAY`, `CPL_VSIL_CURL_USE_HEAD=NO`,
`CPL_VSIL_CURL_CHUNK_SIZE`, `CPL_ZIP_ENCODING` (names in old zips), `GML_EXPOSE_FID=NO`,
`OGR_SQL_STRICT=TRUE`. Keep secrets out of version control.

## 2. Java API

Modules: `jdal-core` + a driver per format (`jdal-driver-gpkg`, `-postgis`, `-geojson`,
`-shapefile`, `-csv`, `-oapif`, `-wfs`, `jdal-gml`), `jdal-sql` (attribute filters and SQL, on `jdal-expr`),
`jdal-ops` (exact spatial tests, JTS), `jdal-utils` (`Translate`, `Info`), `jdal-vsi`,
`jdal-vsi-curl`. Drivers are found on the class path (`ServiceLoader`): add the jar, get the
format. SQLite needs `--enable-native-access=ALL-UNNAMED` on the java command line. Java 26.

### Read

```java
try (Dataset ds = Jdal.open("cities.gpkg")) {           // the driver is recognised from the file
  Layer layer = ds.requireLayer("cities");               // ds.layers() lists them
  for (FieldDefn f : layer.type().fields()) System.out.println(f.name() + " " + f.type());
  try (Stream<Feature> s = layer.features()) {            // always close streams
    s.forEach(f -> System.out.println(f.get("name") + " " + f.geometry().toWkt()));
  }
}
```

`Jdal.open(location, update, options)` takes `true` for update mode and a `Map<String,String>` of
open options (`Map.of("AUTODETECT_TYPE", "YES")`). `Jdal.open("WFS:https://...")` and
`"OAPIF:https://..."` return layers like any other source. A `Feature` has `fid()`, `get("field")`
or `get(index)`, `geometry()`, `with("field", value)` (a changed copy).

### Filter, count, extent

```java
Query q = Query.sql("pop > 100000 AND name LIKE 'B%'")       // OGR SQL WHERE syntax
    .withBbox(new Envelope(0, 55, 15, 65))                   // envelope test
    .withLimit(10);
try (Stream<Feature> s = layer.features(q)) { ... }

Query inside = Query.spatial(SpatialOp.INTERSECTS,           // exact; also WITHIN, CONTAINS, DISJOINT,
    Wkt.read("POLYGON ((0 58, 12 58, 12 62, 0 62, 0 58))")); // TOUCHES, CROSSES, OVERLAPS, EQUALS
long n = layer.count(inside);                                // geometry in the layer's CRS
layer.count();   layer.extent();   layer.feature(fid);
```

Filters are pushed to PostGIS, GeoPackage, WFS and OGC API Features where possible and always
checked again here. String comparisons ignore case as in OGR SQL (`LIKE` does not, `ILIKE` does).

For exact matches of text fields, case included, use `Query.ALL.withValues(Map.of("code", "E6"))`
(add `.withWhere(...)` or `.withSpatial(...)` as usual; `withFilter` replaces the values). PostGIS and
GeoPackage look them up with a plain index; the server's property parameters work this way. In
PostGIS, a query with nothing but such values, a box and a spatial filter is also limited, skipped and
counted by the database, so `items?bbox=...` is cheap on large tables (except a box more than 20
degrees across in another CRS than the data, whose features are read and tested one by one).

```sql
CREATE INDEX ON observations (borehole_fk);   -- serves ?borehole_fk=...
```

#### Attribute filters in databases

`Query.where` means the same on every source; a database only preselects the rows. In PostGIS these
use an index: comparisons of integer, double precision, date and timestamp columns and of FID (the
key), `=` and `IN` on uuid columns, and `=` and `IN` on text and varchar if there is an index on
`lower(column)` (a plain index is not used, as the comparison ignores case):

```sql
CREATE INDEX ON roads (lower(code));
```

GeoPackage layers created by jdal get an R-tree spatial index (layer creation option
`SPATIAL_INDEX=NO` to skip it), which bbox and spatial filters use; a layer without one is read in
full for them.

In GeoPackage the key, and `=` on indexed integer and real columns, use an index (for ranges SQLite
decides, and may scan); text is preselected without one, and dates are not preselected. Filters with arithmetic, functions or casts, `NOT` (except
`IS NOT NULL`), and an `OR` with such a part, read every row. A PostGIS view, or a table without an
integer, text or UUID key of one column, is read in full for attribute filters.

### SQL

```java
try (Layer r = ds.executeSql("SELECT name, pop FROM cities WHERE pop > 100000 ORDER BY pop DESC")) { ... }
try (Layer r = ds.executeSql("SELECT count(*) FROM cities", "OGRSQL")) { ... }   // generic engine
```

GeoPackage and PostGIS run the statement in the database (their SQL); pass `"OGRSQL"` for the
OGR dialect (`OGR_GEOM_AREA`, `FID`, `CAST`, `DISTINCT`, aggregates, joins, `UNION ALL`, `ALTER TABLE`).
Other formats always use the OGR dialect. `executeSql(sql, geometry, dialect)` adds a spatial filter.

### Write

```java
FeatureType type = FeatureType.of("cities", GeometryType.POINT, SpatialReference.fromEpsg(4326),
    List.of(FieldDefn.of("name", FieldType.STRING), FieldDefn.of("pop", FieldType.INTEGER)));
try (Dataset ds = Jdal.create("GPKG", "out.gpkg", Map.of())) {     // dataset creation options
  Layer layer = ds.createLayer(type, Map.of());                    // layer creation options
  layer.insert(Feature.builder(layer.type()).set("name", "Oslo").set("pop", 700000)
      .geometry(Point.xy(10.75, 59.91)).build());
}
try (Dataset ds = Jdal.open("out.gpkg", true, Map.of())) {         // update mode
  Layer layer = ds.requireLayer("cities");
  Feature f = layer.features(Query.sql("name = 'Oslo'")).findFirst().orElseThrow();
  layer.update(f.with("pop", 710000));
  layer.delete(f.fid());   layer.addField(FieldDefn.of("note", FieldType.STRING));
}
```

Field types: `INTEGER`, `INTEGER64`, `REAL`, `STRING`, `BINARY`, `DATE`, `TIME`, `DATETIME` and the
list types. Close the dataset to flush. A layer is not thread safe: use one per thread.

### Convert (what `jdal convert` does)

```java
Translate.translate("in.shp", "out.geojson",
    TranslateOptions.defaults()
        .withDriver("GeoJSON")                                  // else from the extension
        .withSourceSrs(SpatialReference.fromEpsg(32633))
        .withTargetSrs(SpatialReference.fromEpsg(4326))
        .withWhere(f -> ((Integer) f.get("pop")) > 100000)      // any Java predicate
        .withLimit(1000)
        .withLayerOptions(Map.of("GEOMETRY", "AS_WKT")));
```

`Translate.translate(Dataset src, Dataset dst, options)` works on open datasets (also `MemoryDataset`).
Other `with...`: `withLayers`, `withNewLayerName`, `withBbox`, `withSpatialFilter`,
`withForceGeometryType`, `withDatasetOptions`, `withOpenOptions`. `Info.describe(ds, summaryOnly, features)`
returns the `jdal info` text.

### Geometry and CRS

```java
Geometry g = Wkt.read("POLYGON ((0 0, 1 0, 1 1, 0 0))");      // sealed records: Point, LineString, Polygon,
g.toWkt();  g.envelope();  Wkb.write(g);  Wkb.read(bytes);      // MultiPoint, MultiLineString, MultiPolygon,
Point.xy(10.75, 59.91);  Point.xyz(1, 2, 3);                    // GeometryCollection (immutable)
var toUtm = CoordinateTransformation.between(SpatialReference.fromEpsg(4326), SpatialReference.fromEpsg(25833));
Geometry utm = toUtm.transform(Point.xy(10.75, 59.91));         // x = east, y = north; x/y are lon/lat for 4326
SpatialReference.fromUserInput("EPSG:25833");  .fromWkt(wkt);   .toWkt();  .isSame(other)
```

CRS support is what proj4j covers (EPSG codes, PROJ strings); no WKT2/PROJJSON. Curved geometries
are not modelled. For buffer/union and other operations use JTS directly (`jdal-ops` has
`Jts.toJts(geometry)`).

### Virtual files, services, settings, warnings

```java
Vsi.global().writeString("/vsimem/cities.csv", "name,pop\nOslo,700000\n");   // in-memory file
Dataset ds = Jdal.open("/vsimem/cities.csv", false, Map.of("AUTODETECT_TYPE", "YES"));
Vsi.global().readAllBytes("/vsizip//data/a.zip/b.txt");   // /vsigzip/, /vsizip/, /vsisubfile/, /vsimem/,
                                                          // /vsicurl/ (jdal-vsi-curl), /vsistdin/, /vsistdout/
List<String> warnings = Diagnostics.capture(() -> Jdal.open(path).close());      // warnings are not exceptions
```

Errors are `JdalException` (a `RuntimeException`) with the GDAL-style message. Warnings go to the
log unless captured. Settings come from `Config.global().get("GDAL_HTTP_BEARER")` (system property,
environment, `.env`).

### Add a format

Implement `dev.jdal.core.Driver` (`name`, `identify(OpenInfo)`, `open`, optionally `create`),
list the class in `META-INF/services/dev.jdal.core.Driver`, and read files through `Vsi.global()`
(never `java.nio.file` directly) so that `/vsimem/`, zips and URLs work. Port tests from GDAL's
`autotest` and tag them `@Port("autotest/ogr/ogr_x.py::test_name")` (see `CONSTRAINTS.md`).

## 3. Locations (the string you pass to `open` or on the command line)

| form | meaning |
|---|---|
| `data/roads.gpkg`, `roads.shp`, `places.geojson`, `cities.csv` | files; a directory opens as a dataset of the shapefiles or CSVs in it |
| `PG:host=... port=... dbname=... user=... password=...` | PostGIS; layers are tables |
| `WFS:https://host/wfs` or a URL with `SERVICE=WFS` | WFS 1.0/1.1/2.0; `WFS:caps.xml` reads a saved capabilities file |
| `OAPIF:https://host/api` or `.../collections/id` (`WFS3:` also works) | OGC API - Features |
| `CSV:path` | force the CSV driver for other extensions |
| `/vsimem/x` | in-memory file (a GeoPackage there is copied to a temp file and written back when the dataset is closed) |
| `/vsigzip/path.gz`, `/vsizip/archive.zip/member`, `/vsizip/{odd.name}/member` | compressed; they nest, `/vsizip//vsicurl/https://h/a.zip/b.shp` |
| `/vsicurl/https://...` | file on a web server (range requests) |
| `/vsisubfile/offset_size,path` | a byte range |

## 4. When something goes wrong

| message or symptom | usual cause and fix |
|---|---|
| `No such file or directory: ...` | wrong path; the message shows the directory a relative path is relative to (in the interactive mode that is where jdal was started) |
| `No driver recognises '...'` | the file exists but its format is not recognised or has no driver: check `jdal drivers`; for text formats with odd extensions use `CSV:path` |
| `Cannot guess output format of ...` | add `-f GPKG` (or another writable driver from `drivers`) |
| `Driver X cannot create datasets` | the format is read only (WFS, OAPIF, GML) |
| `Warning: Driver CSV does not support FOO layer creation option` | misspelt option; compare with the table above |
| `Expected KEY=VALUE but got 'x'` | `--lco`/`--dsco`/`--oo` need `KEY=VALUE` |
| `Cannot transform (...): Latitude is out of range` | the source CRS is wrong for these coordinates: give `--s_srs` |
| `Unknown CRS` | use `EPSG:nnnn`, a PROJ string or WKT; no WKT2 |
| CSV columns are all strings, no geometry | `--oo AUTODETECT_TYPE=YES`; for coordinates `--oo X_POSSIBLE_NAMES=lon --oo Y_POSSIBLE_NAMES=lat` or `GEOM_POSSIBLE_NAMES=wkt` |
| `HTTP error code : 404, ...` / `WFS server error: ...` | the service said no; check the URL, typename, credentials (`GDAL_HTTP_*`) |
| WFS or OGC API shows no features for a filter | filters are sent when the server supports them and always checked again locally; try without the filter to see what the server returns |
| coordinates swapped (lat/lon) from a WFS | GML with `urn:ogc:def:crs:EPSG::4326` is latitude first and is converted to x,y automatically; if the server mislabels data, use `--s_srs` |
| UnsatisfiedLinkError / native access warning for SQLite | run with `--enable-native-access=ALL-UNNAMED` (`jdal` does) |

## 5. How to help

1. Ask (or infer) the source, the destination, the CRS, and whether only some features are wanted.
2. Give one command or one code block; use real option names from this file only.
3. Suggest `jdal info -s` on the result to check it.
4. If it needs something under "Not in the CLI", give the API version, and say that a CLI option
   does not exist yet.
5. For anything about what jdal can or cannot do (formats, GDAL parity), point to the status table in
   `docs/FEASIBILITY.md` instead of guessing.
