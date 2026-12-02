# From the GeoForge model to the database and the API

The rules a translator will follow, and what they give when applied to the NADAG model
(`geoforge-dsl` commit `d413cb2`) and compared with `nadag-distribusjonsdb.sql`. The rules are
generic; the tags and findings are about NADAG.

## Input

The translator reads the `.geoforge.json` of a root model and of the models it imports. For NADAG
the root is `nadag.geoforge`, which does not import the lab model, so lab types are left out.
The JSON files must be regenerated and committed together with changes to the `.geoforge` files.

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

A `child` property of type T is paired with the `parent` property in T whose type is the owner.

## API rules

| Model | API |
|---|---|
| Concrete feature type | A collection, with the table's name as id |
| `identity` property, or `objid` | Feature id |
| Property name | Property name (`boreNr`, not `borenr`) |
| Property of a datatype | A nested object |
| First geometry property | The collection's geometry; the others are left out |
| `child` and `parent` properties | Links with the properties' names |
| Description | Description of collection or property (text before `<engelsk>`) |

## Result of the comparison

- Every table in the database follows from the model, and the model gives no other tables.
- 26 of the 55 tables match column by column without any tag.
- Flattened datatypes need no tags: `eksternIdentifikasjon.eksternId` is the column `eksternid`.
- Each model type used by a column has one SQL type throughout, so a schema transformation can
  map types by a single table.
- The columns of the other 29 tables differ for the reasons below.

## Changes to the model

Line numbers refer to `dsl/examples/nadag` at `d413cb2`.

### Needed to match the database

| Where | Change | Because the database has |
|---|---|---|
| `nadag-abstrakte-featurtyper.geoforge:109`, `Geotekniskmetode.tilhørerGBU` | `$distdb.column="geotekniskborehullunders_fk"` | that column in all 25 method tables, not `tilhorergbu_fk` |
| `nadag-datatyper.geoforge:164`, `GeotekniskPrøveseriedel.harData` | `$distdb.column="tilhorerproveseriedel_fk"` | not `geotekniskproveseriedel_fk` |
| `nadag.geoforge:26`, `DeformasjonMåling.harOvervåkningObservasjon` | `$distdb.column="tilhorerdeformasjonmaling_fk"` | not `deformasjonmaling_fk` |
| `nadag.geoforge:27`, `DeformasjonMåling.harSetningObservasjon` | `$distdb.column="tilhorerdeformasjonmaling_fk"` | not `deformasjonmaling_fk` |
| `nadag.geoforge:328`, `KjerneBoring.harData` | `$distdb.column="tilhorerkjerneboring_fk"` | not `kjerneboring_fk` |
| `nadag-abstrakte-featurtyper.geoforge:80`, `GeotekniskPrøvetaking.prøvemetode` | `$distdb.column="false"`, or remove it | no column in the 14 sample tables |

`$distdb.column` on a relation names the foreign key column the relation uses, and on any other
property the column; `"false"` means there is none. A property without a column is not served by
the API either. A tag can follow the type:

    parent tilhørerGBU?: GeotekniskBorehullUnders $distdb.column="geotekniskborehullunders_fk"

### Model errors

| Where | Change |
|---|---|
| `nadag.geoforge:154`, `GeotekniskFeltUnders.identifikasjon` | add `identity` |
| `nadag.geoforge:233`, `GeotekniskTolketPunkt.identifikasjon` | add `identity` |
| `nadag.geoforge:160`, `GeotekniskFeltUnders.eksternidentifikasjon` | probably `eksternIdentifikasjon`, as elsewhere |

### Needed to match the current service

The service has eight collections of observation data, which are datatypes in the model. Add
`$oapif.collection="true"` to these properties:

| File and line | Property |
|---|---|
| `nadag-datatyper.geoforge:164` | `GeotekniskPrøveseriedel.harData` |
| `nadag.geoforge:45` | `DynamiskSondering.dynamiskSonderingObservasjon` |
| `nadag.geoforge:305` | `GrunnvannMåling.grunnvannObservasjon` |
| `nadag.geoforge:345` | `KombinasjonSondering.kombinasjonSonderingObservasjon` |
| `nadag.geoforge:408` | `StatiskSondering.statiskSonderingObservasjon` |
| `nadag.geoforge:451` | `Trykksondering.inSituPoretrykkObservasjon` |
| `nadag.geoforge:452` | `Trykksondering.trykksonderingObservasjon` |
| `nadag.geoforge:472` | `Vingeboring.vingeboringObservasjon` |

The service leaves out 17 feature types that have tables: `blokkprove`, `dilatometertest`,
`gassmaling`, `gassprove`, `geotekniskundersokelsegrense`, `graveprove`, `hydraulisktest`,
`kanneprove`, `kjerneboring`, `naverprove`, `platebelastning`, `poretrykkmaling`, `ramprove`,
`sedimentprove`, `skovlprove`, `stempelprove` and `vannprove`. They are served unless tagged
`$oapif.collection="false"` on the type.

### Tags

A tag's name starts with the consumer it is for. A translator reads only its own tags:

| Prefix | For | Tags |
|---|---|---|
| `distdb` | the distribution database | `column` |
| `oapif` | the API | `collection` |

Write `$prefix.name="value"`. Do not use `-name`: the JSON writes it as `true`, like `+name`
(`buildTags` in `packages/cli/src/builder.ts` ignores the sign).

## Other findings

- `GeotekniskTolketPunkt.høyde` is required in the model, but the column is nullable.
- Two types are named `Densitet` (a builtin, and a lab feature type). The translator must use
  qualified names.
- Links to abstract types (`harObservasjon`, `metode`) lead to many collections. jdal links have
  one target, so these are left out for now.
