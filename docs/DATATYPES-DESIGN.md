# Datatypes (embedded objects): design

Status: built are datatype declarations, collect, nested GeoJSON output (so also the server),
automatic flattening in `Translate`, and for nested values that are read: `flatten` and `nested`.
The server's collection schema describes each datatype once under `$defs`. Not built: a flatten
prefix for the targets of a collected object.

## Goal

Models such as SOSI have feature types and **datatypes**: named groups of members that a feature type
uses as the type of a property. A datatype is declared once and used by many feature types. Some
formats can hold such a value as an embedded object, others only as separate fields. jdal should
convert between the two forms, so that, for example, columns of a SQL database are served as one
object by OGC API - Features.

The mechanism is generic. A datatype has no meaning to jdal beyond its members: none is treated as an
identifier, a measure or anything else.

Example, used below:

```
Identifikasjon: lokalId, navnerom, versjonId
```

This is not the JSON subtype of a string field, which holds arbitrary JSON without a declared
structure and is left as it is.

## Not in GDAL

OGR has no object field type; its GML, GMLAS, SOSI and GeoJSON drivers flatten or stringify
structure. There is therefore no GDAL behaviour or autotest to follow. The default behaviour of
drivers stays GDAL's: objects appear only when a mapping asks for them.

## Model

- A datatype has a name and an ordered list of members, each with a name and a type.
- A member may itself be a datatype.
- A feature type records which of its properties are of which datatype (`FeatureType.objects`,
  `ObjectDefn`); inside jdal the field of a member is called `property.member`. The same datatype can be used
  for several properties; the prefix keeps their flat fields apart.
- Only scalar types can be lists. There is no list of a datatype, neither as a property nor as a
  member. A member that is a list of scalars is one field of a list type.
- Values stay flat inside jdal: one value per member. The object is information in the schema, so
  that SQL, filtering and flat drivers work unchanged. Writers that support objects nest the values.

## Mapping operations

Both are configured per layer in the `--mapping` file.

**Collect** fields into an object. The members are named by the datatype or by the mapping.

```json
{"datatypes": {"Identifikasjon": ["lokalId", "navnerom", "versjonId"]},
 "layers": {"veg": {"collect": {
     "identifikasjon": {"type": "Identifikasjon", "prefix": "identifikasjon_"}}}}}
```

- `prefix` takes the fields called prefix + member name. It reverses flattening.
- Where names follow no rule, `from` lists the source field of each member:
  `"from": {"lokalId": "lokalid", "navnerom": "ns"}`.
- Source fields are matched ignoring case. The datatype supplies the member's spelling (`lokalId`,
  although a database may say `lokalid`).
- Member types are those of the source fields; types declared in the datatype are used when values
  are read from JSON.

**Flatten** an object into fields.

```json
{"layers": {"veg": {"flatten": {"identifikasjon": {"prefix": "id_"}}}}}
```

- The fields are called prefix + member name. The default prefix is the property name and `_`; it
  may be empty.
- Nested datatypes add up their prefixes (`a_b_member`).
- A name clash, ignoring case, is an error. Nothing is numbered or renamed silently.

**Nested** values are read as a field holding JSON (nested GeoJSON properties, JSON columns).
`flatten` splits such a field, and `nested` declares it an object of a datatype again:

```json
{"layers": {"veg": {"nested": {"identifikasjon": "Identifikasjon"}}}}
{"layers": {"veg": {"flatten": {"identifikasjon": {"type": "Identifikasjon", "prefix": "id_"}}}}}
```

JSON has no schema, so both name the datatype, and a member that is not a string declares its type
(`{"name": "versjonId", "type": "Integer"}`). A missing member is null, an undeclared one is left
out, and a value that does not fit is an error. The source cannot filter on these members.

## Format support

Each driver states whether it can hold embedded objects.

| The schema has an object, and the target... | Result |
|---|---|
| supports objects | written as an object |
| does not | flattened with the default prefix |
| does not, and the mapping flattens with a prefix | flattened with that prefix |

Explicit flatten and collect belong to the mapping, which is a view of the source. Automatic
flattening depends on the target, so it happens at the writing end (`Translate`), not in the view.

A flattened name can be longer than a format allows (10 characters in shapefile). Such targets need
a short or empty prefix.

## Server

- Items nest the members: `"identifikasjon": {"lokalId": ..., "navnerom": ..., "versjonId": ...}`.
- An object whose members are all null is null.
- The schema of each datatype is described once and referred to by the properties that use it.

## Filtering

Built. `Query.where` keeps the meaning of OGR SQL on every
source. A driver may preselect rows with a condition that accepts at least what the filter accepts
(`DatabaseFilter` for GeoPackage and PostGIS, CQL2 and OGC filters for the web services), and the
whole filter is applied again. A mapped layer gives its source the filter with the source's names
(`WhereRewriter`) and applies the original itself, so that fields left out cannot be named.

A member of a collected object is a field called `property.member`, so it is renamed in the same way.

## Further rules

- `keep`, `drop` and `fields` (renaming) apply to source fields before `collect`. Collecting a field
  that is left out is an error; members are named by `collect`, not by `fields`.
- Filters, SQL and server query parameters reach a member as `property.member`. OGR SQL reads a dot
  as table and field, so in filters the name is quoted.
- Reading a source that already has nested values (GeoJSON) produces objects only when the mapping
  declares the datatype (`nested`).

## Out of scope for now

- **Lists of datatypes.** Not part of the model (see above), which is what lets values stay flat.
- Native composite types of databases.
- Reading structure from GML application schemas or SOSI files.
