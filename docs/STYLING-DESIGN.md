# Design: styling (`jdal-styling`)

Status: steps 1 to 3 of section 11 are done. MapLibre reading, SLD writing, the server, the CLI and the other readers are not started.

## 1. Goal and scope

Read the style sheets that already exist for our layers, convert them to what clients consume, and
draw legends.

- **Authored in:** SLD/SE (GeoServer), MapLibre style JSON, QGIS, MapServer and ArcGIS.
- **Consumed as** (assumed, to be confirmed): SLD/SE, MapLibre, and SVG legends.
- **First:** style sheets, that is rules per layer.
- **Later:** feature styles, carried by each feature (section 6).
- **Not planned:** styling in the GeoForge model; drawing map images (WMS-like).
- **Future:** a map pane with features drawn on top as SVG (section 13).

GDAL has no layer style sheets, so its `autotest` cannot be the referee here, except for feature
style strings (`ogr/ogr_style.py`). Section 9 says what takes its place.

## 2. Modules

| Module | Content | Direction | Depends on |
|---|---|---|---|
| `jdal-expr` | expressions: tree, `WHERE` parsing, type checking, evaluation (taken out of `jdal-sql`) | | `jdal-core`, `jdal-feature`, `jdal-geom`, `jdal-config` |
| `jdal-styling` | model, format SPI, loss report, evaluation against features | | `jdal-feature`, `jdal-expr` |
| `jdal-styling-sld` | SLD 1.0 and SE 1.1 (StAX/DOM) | read, write | `jdal-styling` |
| `jdal-styling-maplibre` | style JSON (`jdal-json`) | read, write | `jdal-styling` |
| `jdal-styling-svg` | legends | write | `jdal-styling` |
| `jdal-styling-qgis` | QML | read | `jdal-styling` |
| `jdal-styling-mapserver` | mapfile | read | `jdal-styling` |
| `jdal-styling-esri` | `drawingInfo`, later `.lyrx` | read | `jdal-styling` |

No new third-party libraries. Formats are plugged in with `ServiceLoader`, and files are read and
written through `Vsi.global()`.

## 3. Model

Immutable records and sealed types, close to OGC SymCore and Symbology Encoding.

```
StyleSheet(name, title, List<LayerStyle>)
LayerStyle(layer, List<Rule>)
Rule(name, title, filter, ScaleRange, isElse, List<Symbolizer>)
Symbolizer = Marker | Line | Fill | Text
```

- **Draw order** is the order of rules and of symbolizers within a rule. Formats that stack symbol
  layers (QGIS, MapServer `STYLE`) become several symbolizers.
- **Rule matching:** SLD draws every rule that matches; categorized and class based renderers
  (QGIS, MapServer, ArcGIS) draw the first. `LayerStyle` has to record which applies.
- **Values** (colour, width, size, label text) are expressions, a literal being the simplest.
- **Units** are explicit: px, mm, pt or ground metres. Readers apply their format's default.
- **Scale** is stored as scale denominators. Conversion to and from MapLibre zoom levels takes the
  tile grid and latitude as parameters.
- **Symbolizers stand alone**, usable without a rule, for legends and feature styles.
- **Titles** are kept wherever the source has them, as legends need them.

## 4. Expressions and filters

Styling shares the expression model of queries instead of having its own. It moves to a module of
its own, `jdal-expr`, so that styling does not depend on SQL.

Before the move: `Query.where` is OGR SQL text, `jdal-sql` parsed it into a package-private tree
(`Ast`), and `WhereFilter` is a public, reduced view of it for translation to CQL2 and OGC filters.
Arithmetic and functions show there as `Unsupported` or `Other`.

### 4.1 Taking `jdal-expr` out of `jdal-sql` (done)

The expression classes do not use the `SELECT` machinery, so the cut is clean:

| To `jdal-expr` | Stays in `jdal-sql` |
|---|---|
| `Lexer`, the expression part of `Parser` and `Ast`, `Binder`, `Bound`, `FieldList`, `Eval`, `Values`, `Val`, `SqlType`, `SqlOp`, `CNum`, `Text`, `WhereFilter`, `WhereRewriter` | the `SELECT` part of `Parser` and `Ast`, `Plan`, `SelectLayer`, `UnionAllLayer`, `Joiner`, `Ddl`, `OgrSqlEngine`, `DatabaseFilter`, `FilterNames` |

- `Parser` was split into `ExprParser` and a `Parser` for statements that extends it; the statement
  part of `Ast` became `Statements`.
- The new package is `dev.jdal.expr`. What `jdal-sql` uses is now public, more widely than strictly
  needed; apart from `WhereFilter` it is not a stable interface.
- `jdal-filter` compiles against `jdal-expr`, and keeps `jdal-sql` as a runtime dependency, as the
  web drivers apply filters locally through it.
- `jdal-core`'s `SqlEngine`, which compiles `Query.where`, is still implemented by `jdal-sql`.
- No change in behaviour: the same tests pass in every module before and after.

### 4.2 Changes for styling

1. A public expression tree that is complete and can be built from code. Whether that is a widened
   `WhereFilter` or a new type that `WhereFilter` is derived from is decided in step 2.
2. Evaluation by the existing engine (`Binder`, `Eval`), so a style filter and a query agree.
3. Node types for styling that the `WHERE` parser never produces: interpolate, step, match,
   current scale or zoom. Translators for queries report them as unsupported.
4. Case sensitivity stated per comparison. OGR SQL ignores case when comparing strings (`=`, `<>`,
   ordering, `IN`, `BETWEEN`, though not `LIKE` by default); SLD, MapLibre and QGIS do not by
   default.

Queries must behave as before: parsing, evaluation, error messages, pushdown to databases and
services. The ported SQL and filter tests guard this.

To check in step 2: null handling (OGR SQL is three-valued) and type coercion differ between
formats, and may need the same explicit treatment as case.

### 4.3 Evaluation settings (decided)

`Expression` is a type of its own in `jdal-expr`; `WhereFilter` is unchanged. `ExpressionEvaluator`
types comparisons with the same `Binder` that filters use and computes them with `Eval`, and
departs from that only where `EvalSettings` say so. The settings belong to a style sheet and are
set by its reader; filters use `EvalSettings.OGR_SQL`.

| Setting | `OGR_SQL` | SLD reader |
|---|---|---|
| strings | ignored, except by `LIKE` | case matters (`matchCase="false"` overrides per comparison) |
| nulls | unknown, as SQL | unknown (**to be verified** against GeoServer and MapServer) |
| missing field | error | null, reported |
| type mismatch | error | unknown, reported |

"Unknown" means that neither a comparison nor its negation holds. `StyleCheck` lists what in a layer
style does not fit a feature type.

Database pushdown assumes OGR SQL behaviour. A style rule used to select features from a database
must be evaluated locally unless pushing it down is known to be safe.

## 5. Reading, writing and the loss report

Writing exists for conversion. Serving a style file in its own encoding needs neither a reader nor
a writer; serving it in another needs both.

No pair of formats converts fully, so every read and write returns its result together with what
was dropped or approximated, naming the rule or layer. Nothing is dropped silently
(`Diagnostics.warn` in the CLI and server).

```java
interface StyleFormat {          // a ServiceLoader service
  String name();                 // "sld", "maplibre", ...
  List<String> mediaTypes();
  boolean identify(...);         // header sniffing, as drivers do
  Converted<StyleSheet> read(...);
  Converted<byte[]> write(...);  // optional
}
```

## 6. Feature styles (later)

OGR Feature Style Strings map onto the symbolizers: `PEN` to Line, `BRUSH` to Fill, `SYMBOL` to
Marker, `LABEL` to Text. To add them:

- a parser and writer for the string;
- a nullable style on `Feature`, keeping the present constructor. Code that rebuilds a feature
  from another (memory layers, mapping, SQL, `Translate`, some drivers) must carry it over;
- `OGR_STYLE` in OGR SQL returning it (now always empty);
- precedence: a feature's own style overrides the style sheet.

Nothing in jdal produces them yet (KML, DXF, MapInfo and DGN are not ported), so this waits for a
driver that needs it. Until then the only requirement is that symbolizers stand alone.

## 7. Formats

- **SLD/SE:** both versions. GeoServer vendor options are common; support those found in our
  styles and report the rest. GeoServer's CSS and YSLD are not planned.
- **MapLibre:** a style layer is one symbolizer with a filter and zoom range, so one `LayerStyle`
  becomes several. Icons and patterns are in sprite sheets. Only the expression operators with a
  counterpart in section 4 are read.

  Reading: each drawing layer is a rule of the layer named by its `source-layer`, else its
  `source`; neighbours with the same filter, zoom levels and title are one rule. Hidden and
  backdrop layers are left out. Evaluation is case sensitive with null as a value. Colours are
  split into colour and opacity. A sprite image becomes an SVG data URI showing its part of the
  sheet, so no pixels are decoded; the sprite is read only from a web address or from beside the
  style. A server taking styles from others must restrict the web addresses too. Zoom limits
  become scales at the latitude given to the reader.
- **QGIS:** QML, from files or from the `layer_styles` table in GeoPackage and PostGIS. Renderers:
  single and categorized first, then graduated and rule based. QGIS has its own expression
  language, which needs a parser into the shared model; start with comparisons and logic.
- **MapServer:** mapfile `LAYER`, `CLASS`, `STYLE` and `LABEL`, with `CLASSITEM`, MapServer
  expressions, `INCLUDE` and symbol files. Whether this is needed depends on how much of our
  MapServer styling is in mapfiles and how much in SLD.
- **ArcGIS:** `drawingInfo` from a service's REST description first (simple, unique value and class
  breaks renderers), then `.lyrx` (CIM JSON). Binary `.lyr` is not supported; Arcade expressions
  are reported.

Known limits of what is built:

- SLD: no spatial or feature id filters and no functions beyond `Recode`, `Categorize` and
  `Interpolate` (the rule is dropped); one `UserStyle` per layer; vendor options are ignored;
  geometry expressions are ignored.
- MapLibre: `LIKE` only with `%` at the ends; an `ElseFilter` does not account for other scale
  ranges among the rules. Images (below) depend on the feature only through `match` and `step`
  (colour, opacity, outline) and `icon-size`; interpolated colours of a mark get the default.
- Legends: a data-driven rule is expanded on its first `match`, `step` or `interpolate` of a
  property; images are embedded only from files named as images, and the server step must also
  restrict where from.

### 7.1 Images in MapLibre styles

MapLibre draws only circles by itself. Other marks and hatch patterns are drawn by
`jdal-styling-svg` and put into the style, as
`metadata["jdal:images"][name] = {svg, width, height}`; external graphics as `{url, height}`, files
embedded as data URIs. Layers refer to them by `icon-image` and `fill-pattern`. Names depend on the
content.

The client adds them to its map. `jdal-images.js` in the `jdal-styling-maplibre` jar
(`dev/jdal/styling/maplibre/`) does it:

```js
map.on('style.load', () => addStyleImages(map, map.getStyle()));
```

A tool that does not know this convention shows these symbols as missing; for that a sprite sheet
would be needed, which takes a PNG renderer. The script has been tried in headless Chrome with
MapLibre GL JS 5.7.0 on NADAG data (`jdal-nadag-sample/map`), at pixel ratio 1. MapLibre
asks for pattern sides that are powers of two for seamless tiling.

## 8. SVG legends

One entry per rule: a point, line or polygon sample and the rule's title, optionally only the rules
in effect at a given scale.

- Written as text with the JDK's XML writer; no `java.desktop`.
- Dashes, standard marker shapes and hatches become SVG; external icons are embedded.
- Label widths are estimated, as there are no font metrics, so the layout leaves wide margins.
- Data-driven values: `match` gives one entry per value, `interpolate` and `step` sampled entries.
  Other expressions are reported.
- PNG legends would need a renderer on `java.desktop`, as a separate module.

## 9. Testing

- Real styles of ours, a few per format, as test input. Check that they may be committed.
- Written SLD is validated against the OGC schemas with `javax.xml.validation`.
- Written MapLibre is compared with expected files; checking against the MapLibre validator is a
  manual step.
- Round trips (read, write, read) give an equal model for what the format supports.
- Rule selection is tested against features, including case and null cases.
- Visual comparison with the source tool is manual, helped by the legends.

MapLibre output was checked by hand with `@maplibre/maplibre-gl-style-spec` 27.1.0 (the converted
test SLD and a style using most of the model: no errors). The tests only check the shape of the
expressions, so repeat this after changing the writer.

NGU's nine published MapLibre styles are test input (`jdal-styling-maplibre/src/test/resources/ngu`).

Not yet in place: schema validation (there is no SLD writer yet) and any real SLD of ours.

## 10. Server and CLI

- Server (done): the configuration lists style files per collection, by name. `items?f=svg` draws
  the features of a box in Web Mercator, `items/{id}?f=svg` one of them,
  `collections/{id}/legend` gives the legend, `/map?collections=a,b` a map of several (a layer
  each, switched on and off), and `items?f=html` of one: Leaflet with the SVG
  over a background, asked for again after each zoom and when the view leaves what was asked for.
  Both `jdal serve` and the Jakarta REST adapter, through `FeatureApi`.
- Server, not done: resources of the draft OGC API - Styles (`/styles`), OGC API - Maps (`/map`,
  which the same drawing could serve), several collections in one picture, `Accept` negotiation.
- CLI: `jdal style` converts a style and writes its legend, printing the loss report. (done)
- Large layers in a MapLibre client need vector tiles, which jdal does not have.

## 11. Steps

1. `jdal-expr` taken out of `jdal-sql`, behaviour unchanged. (done)
2. The public expression tree and styling nodes; the `jdal-styling` model. (done)
3. SLD reading, MapLibre writing, simple SVG legends. (done)
4. MapLibre reading (done), SLD writing.
5. The CLI command (`jdal style`) and the server's pictures, legend and map view. (done)
6. QGIS, MapServer and ArcGIS readers, in the order our styles call for.
7. Feature styles, when a driver needs them.

Each new module goes in the root `pom.xml`, the README module list and the status table in
`FEASIBILITY.md`.

## 12. Open questions

1. How many layers are styled in each tool? This orders step 6.
2. Is MapServer styling in mapfiles, SLD or both?
3. Are SLD, MapLibre and SVG enough as output, or must styles go back to QGIS or ArcGIS?
4. Does any client need PNG legends?
5. Are there external symbols, fonts or sprite sheets that styles depend on, and where are they?

## 13. The map view with SVG features (built)

`jdal-styling-svg`'s `MapImage` draws features with a style: one pass per layer style, feature by
feature as SLD does or symbolizer by symbolizer as MapLibre does (`LayerStyle.Order`), groups with
`data-id`, point symbols and patterns defined once and referred to, labels on top
without collision handling, and not line offsets.

Scale limits are judged by the scale of the projection (Web Mercator), as GeoServer does, so the
zoom limits of a MapLibre style are exactly those of the web map. Sizes in ground units use the
ground scale at the middle of the picture. `jdal style --latitude`, which turns SLD scales into
zoom levels, takes ground scales instead: the two differ by the cosine of the latitude, which is to
be settled against our own styles. Where no rule applies, nothing is read.

The page (`items?f=html`) is a fixed template with Leaflet, served by the API from its WebJar. A
configurable template is not designed. A picture holds at most 10000
features. Nothing is cached, and nothing is clipped to the box: a large geometry is written whole.
