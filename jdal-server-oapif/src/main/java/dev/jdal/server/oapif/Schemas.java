package dev.jdal.server.oapif;

import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldDomain;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import dev.jdal.feature.GeomFieldDefn;
import dev.jdal.feature.ObjectDefn;
import dev.jdal.feature.ObjectPart;
import dev.jdal.geom.GeometryType;
import dev.jdal.json.Json;
import dev.jdal.json.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * JSON Schemas of fields and of a collection's features, after the draft of OGC API - Features Part
 * 5. Datatypes, which the draft does not cover, are described once under {@code $defs}, and
 * codelists as {@code enum}, with {@code oneOf} where the codes have labels.
 */
final class Schemas {

  private Schemas() {}

  /** The schema of the features of a collection, as its items give them. */
  static JsonObject collection(Collection c, String url) {
    FeatureType type = c.layer().type();
    Map<String, ObjectDefn> objects = new HashMap<>(); // by the fields that make them up
    for (ObjectDefn o : type.objects()) o.fieldNames().forEach(n -> objects.put(n, o));
    var definitions = new LinkedHashMap<String, Object>();
    var properties = new LinkedHashMap<String, Object>();
    var required = new ArrayList<String>();

    String id = type.fieldIndex("id").isPresent() ? "featureId" : "id";
    boolean number =
        c.layer()
            .idField()
            .map(n -> type.fields().get(type.requireFieldIndex(n)).type())
            .map(t -> t == FieldType.INTEGER || t == FieldType.INTEGER64)
            .orElse(true);
    properties.put(
        id,
        ordered("type", number ? "integer" : "string", "readOnly", true, "x-ogc-role", "id"));
    int sequence = 1;
    if (c.hasGeometry()) {
      GeomFieldDefn g = type.geomFields().getFirst();
      properties.put(
          g.name().isEmpty() ? "geometry" : g.name(),
          ordered(
              "x-ogc-role", "primary-geometry",
              "format", geometryFormat(g.type()),
              "x-ogc-propertySeq", sequence++));
    }
    for (FieldDefn f : type.fields()) {
      ObjectDefn object = objects.get(f.name());
      if (object == null) {
        Map<String, Object> schema = returned(f, f.name());
        schema.put("x-ogc-propertySeq", sequence++);
        properties.put(f.name(), schema);
        if (!f.nullable()) required.add(f.name());
      } else if (!properties.containsKey(object.name())) {
        Map<String, Object> schema = object(type, object, definitions);
        schema.put("x-ogc-propertySeq", sequence++);
        properties.put(object.name(), schema);
      }
    }

    for (Links.Link link : c.links()) {
      if (link.several()) continue; // not a property of items
      Map<String, Object> schema =
          ordered(
              "title", link.name(),
              "type", "object",
              "readOnly", true,
              "properties",
                  ordered(
                      "title", ordered("type", "string"),
                      "href", ordered("type", "string", "format", "uri")),
              "x-ogc-propertySeq", sequence++);
      properties.put(link.name(), schema);
    }

    properties.forEach(
        (name, schema) -> {
          @SuppressWarnings("unchecked")
          var map = (Map<String, Object>) schema;
          describe(map, c.description().property(name));
        });
    var out = new LinkedHashMap<String, Object>();
    out.put("$schema", "https://json-schema.org/draft/2020-12/schema");
    out.put("$id", url);
    out.put("type", "object");
    out.put("title", c.title());
    if (c.description().description() != null) {
      out.put("description", c.description().description());
    }
    out.put("properties", properties);
    if (!required.isEmpty()) out.put("required", required);
    out.put("additionalProperties", false);
    if (!definitions.isEmpty()) out.put("$defs", definitions);
    return (JsonObject) Json.of(out);
  }

  /** Puts the configured title and description of a property in its schema. */
  static void describe(Map<String, Object> schema, CollectionDescription.Property p) {
    if (p == null) return;
    if (p.title() != null) schema.put("title", p.title());
    if (p.description() != null) schema.put("description", p.description());
  }

  /** The names of the properties items give, which descriptions can be about. */
  static Set<String> propertyNames(Collection c) {
    FeatureType type = c.layer().type();
    var names = new LinkedHashSet<String>();
    names.add(type.fieldIndex("id").isPresent() ? "featureId" : "id");
    if (c.hasGeometry()) {
      String g = type.geomFields().getFirst().name();
      names.add(g.isEmpty() ? "geometry" : g);
    }
    var inObjects = new HashSet<String>();
    for (ObjectDefn o : type.objects()) {
      names.add(o.name());
      o.fieldNames().forEach(inObjects::add);
    }
    for (FieldDefn f : type.fields()) if (!inObjects.contains(f.name())) names.add(f.name());
    for (Links.Link link : c.links()) names.add(link.name());
    return names;
  }

  /** The schema of an embedded object: a reference to its datatype, if it has one. */
  private static Map<String, Object> object(
      FeatureType type, ObjectDefn object, Map<String, Object> definitions) {
    var members = new LinkedHashMap<String, Object>();
    for (ObjectPart part : object.parts()) {
      members.put(
          part.name(),
          switch (part) {
            case ObjectDefn.Member m ->
                returned(type.fields().get(type.requireFieldIndex(m.field())), m.name());
            case ObjectDefn o -> object(type, o, definitions);
          });
    }
    // an object with no values is null
    List<String> types = List.of("object", "null");
    Map<String, Object> definition =
        ordered("type", types, "properties", members, "additionalProperties", false);
    if (object.datatype() == null) {
      definition.put("title", object.name());
      return definition;
    }
    definition.put("title", object.datatype());
    // collected members take their types from the source, so one datatype can come out in two ways
    String name = object.datatype();
    for (int n = 2; definitions.containsKey(name) && !definitions.get(name).equals(definition); n++) {
      name = object.datatype() + "_" + n;
    }
    definitions.put(name, definition);
    return ordered(
        "title",
        object.name(),
        "type",
        types,
        "$ref",
        "#/$defs/" + name.replace("~", "~0").replace("/", "~1"));
  }

  /** The schema of a field as items give it, where a missing value is null. */
  private static Map<String, Object> returned(FieldDefn field, String title) {
    Map<String, Object> out = property(field, title);
    if (field.subType() == FieldSubType.JSON && !field.type().isList()) {
      out.put("type", field.nullable() ? List.of("object", "array", "null")
          : List.of("object", "array"));
    } else if (field.nullable()) {
      out.put("type", List.of(out.get("type"), "null"));
    }
    if (field.nullable() && out.get("enum") instanceof List<?> codes) {
      out.put("enum", withNull(codes, null));
      if (out.get("oneOf") instanceof List<?> labelled) {
        out.put("oneOf", withNull(labelled, ordered("const", null)));
      }
    }
    return out;
  }

  private static List<Object> withNull(List<?> list, Object nothing) {
    List<Object> out = new ArrayList<>(list);
    out.add(nothing);
    return out;
  }

  /** The schema of the values of a field, without null: what can be asked for. */
  static Map<String, Object> property(FieldDefn field, String title) {
    var out = new LinkedHashMap<String, Object>();
    out.put("title", title);
    String description = field.comment();
    FieldDomain domain = field.domain();
    if (description == null && domain != null) description = domain.description();
    if (description != null) out.put("description", description);
    if (field.type().isList()) {
      out.put("type", "array");
      var items = new LinkedHashMap<String, Object>();
      items.put(
          "type",
          switch (field.type()) {
            case INTEGER_LIST, INTEGER64_LIST ->
                field.subType() == FieldSubType.BOOLEAN ? "boolean" : "integer";
            case REAL_LIST -> "number";
            default -> "string";
          });
      codes(items, field);
      out.put("items", items);
      return out;
    }
    out.put("type", type(field));
    if (field.subType() == FieldSubType.UUID) out.put("format", "uuid");
    switch (field.type()) {
      case DATE -> out.put("format", "date");
      case TIME -> out.put("format", "time");
      case DATETIME -> out.put("format", "date-time");
      case STRING -> {
        if (field.width() > 0) out.put("maxLength", field.width());
      }
      default -> {}
    }
    codes(out, field);
    return out;
  }

  /** The JSON type of a field that is not a list. */
  static String type(FieldDefn field) {
    if (field.subType() == FieldSubType.BOOLEAN) return "boolean";
    if (field.subType() == FieldSubType.JSON) return "object";
    return switch (field.type()) {
      case INTEGER, INTEGER64 -> "integer";
      case REAL -> "number";
      default -> "string";
    };
  }

  private static void codes(Map<String, Object> schema, FieldDefn field) {
    FieldDomain domain = field.domain();
    if (domain == null) return;
    List<Object> values = new ArrayList<>();
    List<Object> labelled = new ArrayList<>();
    boolean labels = false;
    for (var code : domain.codes().entrySet()) {
      Object value = value(code.getKey(), field.type());
      if (value == null) continue;
      values.add(value);
      labels |= code.getValue() != null;
      labelled.add(
          ordered(
              "const", value,
              "title", code.getValue() != null ? code.getValue() : code.getKey()));
    }
    schema.put("enum", values);
    if (labels) schema.put("oneOf", labelled);
    schema.put("x-jdal-codelist", domain.name());
  }

  /** The code as a value of the field's type, or null if it is not one. */
  private static Object value(String code, FieldType type) {
    try {
      return switch (type) {
        case INTEGER, INTEGER64, INTEGER_LIST, INTEGER64_LIST -> Long.valueOf(code);
        case REAL, REAL_LIST -> Double.valueOf(code);
        default -> code;
      };
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static String geometryFormat(GeometryType type) {
    return switch (type) {
      case POINT,
          LINESTRING,
          POLYGON,
          MULTIPOINT,
          MULTILINESTRING,
          MULTIPOLYGON,
          GEOMETRYCOLLECTION ->
          "geometry-" + type.name().toLowerCase(Locale.ROOT);
      default -> "geometry-any";
    };
  }

  private static Map<String, Object> ordered(Object... pairs) {
    var out = new LinkedHashMap<String, Object>();
    for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i + 1]);
    return out;
  }
}
