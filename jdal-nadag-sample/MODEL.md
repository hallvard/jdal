# From the GeoForge model to the database and the API

The rules that the generators in `geoforge-dsl/java-gen` (`db-schema-generator`, `jdal-config-generator`) follow, and what they give
when applied to the NADAG model and compared with `nadag-distribusjonsdb.sql`. The rules are
generic; the tags and findings are about NADAG. `DbSchemaGenerator` and `JdalConfigGenerator` are where the rules are.

## Input

The generators read the `.geoforge.json` of a root model and of the files its references name
(`sourceFile`). The JSON files must be regenerated and committed together with changes to the
`.geoforge` files. A type has the tags of its package, unless it sets them itself.

The NADAG model refers to the lab model, whose tables are not in the distribution database.
The options next to the model limit the types with patterns on qualified names: `exclude.types` in
`db-options.json` is `no.ngu.nadag.lab.**` (types that have no tables, so there are no links to them
either), and `include.root-types` in `jdal-options.json` is `no.ngu.nadag.**` (the types that become
collections). `*` matches within
a package, `**` across packages. A tag `-oapif.collection` on a type or package works as well.

## Database rules

| Model | Database |
|---|---|
| Concrete feature type | Table named after the type, with inherited properties. Abstract types have none |
| Any name | Lower case, with æ→e, ø→o, å→a |
| `identity` property | Primary key. Without one, an integer `objid` |
| Property of a datatype, at most one | The datatype's members as columns, without prefix |
| Property of a datatype, many | Table named after the datatype, with `objid` and `<owner type>_fk` |
| Property of a code list, many | Table `<owner>_<code list>` with `<owner>_fk` and `<code list>_fk` |
| `child` and `parent` pair, one to many | Column `<parent property>_fk` in the child's table |
| `child` and `parent` pair, many to many | Table `<parent property>_<child property>`, with `<each>_fk` |
| Every table | A column `objtype`, which the API leaves out |

The foreign key of a datatype with many values is `<owner type>_fk`, or the tag on the property
that has them.

A `child` property of type T is paired with the `parent` property in T whose type is the owner.

## API rules

| Model | API |
|---|---|
| Concrete feature type | A collection, with the table's name as id |
| Datatype with its own table | A collection, with the table's name as id |
| `identity` property, or `objid` | Feature id |
| Property name | Property name (`boreNr`, not `borenr`) |
| Property of a datatype | A nested object |
| First geometry property | The collection's geometry; the others are left out |
| `child` and `parent` properties | Links with the properties' names; those of `child` are marked as such |
| `child` property of a datatype | The same as without `child`: a table of data |
| Description | Description of collection or property (text before `<engelsk>`) |
| Type name | Title of the collection |
| Datatype with its own table | Links both ways: from the owner by the property's name, back by the owner type's name |

## Result of the comparison

Against `geoforge-dsl` commit `901f06f`, with the tags below applied:

- Every table in the database follows from the model, and the model gives no other tables.
  All 55 tables match column by column.
- Flattened datatypes need no tags: `eksternIdentifikasjon.eksternId` is the column `eksternid`.
- Each model type used by a column has one SQL type throughout, so a schema transformation can
  map types by a single table.
- `GeotekniskTolketPunkt.høyde` is required in the model, but the column is nullable.

## Tags used so far

| Where | Tag | Because the database has |
|---|---|---|
| `Geotekniskmetode.tilhørerGBU` | `$distdb.column="geotekniskborehullunders_fk"` | that column in all 25 method tables, not `tilhorergbu_fk` |
| `GeotekniskPrøveseriedel.harData` | `$distdb.column="tilhorerproveseriedel_fk"` | not `geotekniskproveseriedel_fk` |
| `DeformasjonMåling.harOvervåkningObservasjon` and `harSetningObservasjon` | `$distdb.column="tilhorerdeformasjonmaling_fk"` | not `deformasjonmaling_fk` |
| `KjerneBoring.harData` | `$distdb.column="tilhorerkjerneboring_fk"` | not `kjerneboring_fk` |
| `GeotekniskPrøvetaking.prøvemetode` | `$distdb.column="false"` | no column in the 14 sample tables |

`$distdb.column` on a relation names the foreign key column the relation uses, and on any other
property the column; `"false"` (or `-distdb.column`) means there is none. A property without a
column is not served by the API either. A tag can follow the type:

    parent tilhørerGBU?: GeotekniskBorehullUnders $distdb.column="geotekniskborehullunders_fk"

### Differences from the current service

Nothing needs a tag to match the service, because every concrete feature type and every datatype
with its own table is a collection by default. The service leaves out some of them, so the API
will have more collections than the service:

- 17 feature types: `blokkprove`, `dilatometertest`, `gassmaling`, `gassprove`,
  `geotekniskundersokelsegrense`, `graveprove`, `hydraulisktest`, `kanneprove`, `kjerneboring`,
  `naverprove`, `platebelastning`, `poretrykkmaling`, `ramprove`, `sedimentprove`, `skovlprove`,
  `stempelprove` and `vannprove`;
- 10 of the 18 observation data tables: `deformasjonmaledata`, `deformasjonovervakningdata`,
  `dilatometertestdata`, `dissipasjondata`, `gassdata`, `hydrauliskedata`, `kjerneboringdata`,
  `overvakningdata`, `platebelastningdata` and `poretrykkdata`.

A collection is turned off by `$oapif.collection="false"` (later `-oapif.collection`) on the type,
or on the property whose datatype has the table.

### Tags

A tag's name starts with the consumer it is for. A generator reads only its own tags:

| Prefix | For | Tags |
|---|---|---|
| `distdb` | the distribution database | `column` |
| `oapif` | the API | `collection` |

Write `$prefix.name="value"`, `+prefix.name` (the JSON has `true`) or `-prefix.name` (`false`).

## Other findings

- Two types are named `Densitet` (a builtin, and a lab feature type). The generators must use
  qualified names.
- A `child` relation to an abstract type (`metode`) is one link to all its kinds. Items do not have
  it; `expand` of a download does. Other relations to several collections are left out.
