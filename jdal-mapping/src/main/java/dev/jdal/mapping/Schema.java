package dev.jdal.mapping;

import dev.jdal.core.Dataset;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldDomain;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import dev.jdal.feature.GeomFieldDefn;
import dev.jdal.geom.GeometryType;
import dev.jdal.json.Json;
import dev.jdal.json.JsonBoolean;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.srs.SpatialReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The layers of a dataset that does not exist yet: their fields with types, whether a value is
 * required, codelists and descriptions, and the geometry. It makes an empty GeoPackage (or whatever
 * can create layers) whose tables are what a model says, before any data is loaded.
 *
 * <pre>
 * {"codelists": {"Medium": {"M": "Mineral soil", "O": "Organic soil"}},
 *  "layers": {"samples": {
 *    "description": "Soil samples",
 *    "id": "fid",
 *    "geometry": {"name": "geom", "type": "Point", "crs": "EPSG:25833"},
 *    "fields": {
 *      "sampleNumber": {"type": "Integer", "required": true, "unique": true},
 *      "medium": {"type": "String", "codelist": "Medium", "description": "What was sampled"},
 *      "comment": "String"}}}}
 * </pre>
 *
 * <p>A field is a type name ({@code Integer}, {@code Integer64}, {@code Real}, {@code String},
 * {@code Date}, {@code DateTime}, {@code Time}, {@code Binary} or a list type such as {@code
 * StringList}) or an object with {@code type} and any of {@code required}, {@code unique}, {@code
 * default} (SQL text), {@code width}, {@code subtype} ({@code Boolean}, {@code JSON}, ...), {@code
 * title}, {@code description} and {@code codelist}. A layer without {@code geometry} is a table of
 * values. Codelists are written as in a mapping: a list of codes, or an object of codes and labels.
 *
 * @param codelists by name
 * @param layers in order
 */
public record Schema(Map<String, FieldDomain> codelists, List<LayerSchema> layers) {

  /**
   * @param type the feature type to create
   * @param description what the layer holds, or null
   * @param id the name of the key column, or null to let the driver choose
   */
  public record LayerSchema(FeatureType type, String description, String id) {}

  public Schema {
    codelists = Collections.unmodifiableMap(new LinkedHashMap<>(codelists));
    layers = List.copyOf(layers);
  }

  /** Reads the schema file (any path that the virtual file system reads). */
  public static Schema read(String path) {
    try {
      return parse(dev.jdal.vsi.Vsi.global().readString(path));
    } catch (java.io.IOException e) {
      throw new JdalException("Cannot read schema " + path + ": " + e.getMessage(), e);
    }
  }

  public static Schema parse(String text) {
    JsonObject root = Mapping.object(Json.parse(text), "the schema");
    Mapping.only(root, "the schema", "codelists", "layers");
    var codelists = new LinkedHashMap<String, FieldDomain>();
    if (root.has("codelists")) {
      Mapping.object(root.get("codelists"), "codelists")
          .members()
          .forEach((name, v) -> codelists.put(name, Mapping.codelist(name, v)));
    }
    var layers = new ArrayList<LayerSchema>();
    Mapping.object(root.path("layers"), "layers")
        .members()
        .forEach((name, v) -> layers.add(layer(name, v, codelists)));
    if (layers.isEmpty()) throw error("the schema has no layers");
    return new Schema(codelists, layers);
  }

  private static LayerSchema layer(String name, JsonValue value, Map<String, FieldDomain> lists) {
    String where = "layer '" + name + "'";
    JsonObject o = Mapping.object(value, where);
    Mapping.only(o, where, "description", "id", "geometry", "fields");
    var geoms = new ArrayList<GeomFieldDefn>();
    if (o.has("geometry")) {
      JsonObject g = Mapping.object(o.get("geometry"), where + ", geometry");
      Mapping.only(g, where + ", geometry", "name", "type", "crs");
      GeometryType type;
      try {
        type = g.has("type") ? GeometryType.fromName(text(g, "type", where)) : GeometryType.UNKNOWN;
      } catch (IllegalArgumentException e) {
        throw error(where + ", geometry: " + e.getMessage());
      }
      SpatialReference srs = null;
      if (g.has("crs")) {
        try {
          srs = SpatialReference.fromUserInput(text(g, "crs", where));
        } catch (RuntimeException e) {
          throw error(where + ", geometry crs: " + e.getMessage());
        }
      }
      geoms.add(GeomFieldDefn.of(g.has("name") ? text(g, "name", where) : "geom", type, srs));
    }
    var fields = new ArrayList<FieldDefn>();
    Mapping.object(o.path("fields"), where + ", fields")
        .members()
        .forEach((field, v) -> fields.add(field(where, field, v, lists)));
    var names = new java.util.HashSet<String>();
    for (FieldDefn f : fields) {
      if (!names.add(f.name().toLowerCase(Locale.ROOT))) {
        throw error(where + " has the field '" + f.name() + "' twice");
      }
    }
    return new LayerSchema(
        new FeatureType(name, fields, geoms),
        o.has("description") ? text(o, "description", where) : null,
        o.has("id") ? text(o, "id", where) : null);
  }

  private static FieldDefn field(
      String layer, String name, JsonValue value, Map<String, FieldDomain> lists) {
    String where = "layer '" + layer + "', field '" + name + "'";
    JsonObject o = value instanceof JsonString s ? new JsonObject(Map.of("type", s)) : Mapping.object(value, where);
    Mapping.only(
        o, where, "type", "required", "unique", "default", "width", "subtype", "title",
        "description", "codelist");
    FieldType type = fieldType(text(o, "type", where), where);
    FieldSubType subType = FieldSubType.NONE;
    if (o.has("subtype")) {
      String wanted = text(o, "subtype", where);
      subType =
          java.util.Arrays.stream(FieldSubType.values())
              .filter(t -> t.name().equalsIgnoreCase(wanted))
              .findFirst()
              .orElseThrow(() -> error(where + ", unknown subtype '" + wanted + "'"));
    }
    FieldDomain domain = null;
    if (o.has("codelist")) {
      String list = text(o, "codelist", where);
      domain = lists.get(list);
      if (domain == null) throw error(where + ", no codelist '" + list + "'");
    }
    return new FieldDefn(
        name,
        type,
        subType,
        o.has("width") ? (int) number(o, "width", where) : 0,
        0,
        !flag(o, "required", where),
        flag(o, "unique", where),
        o.has("default") ? text(o, "default", where) : null,
        o.has("title") ? text(o, "title", where) : null,
        o.has("description") ? text(o, "description", where) : null,
        domain);
  }

  private static FieldType fieldType(String name, String where) {
    for (FieldType t : FieldType.values()) {
      if (t.displayName().equalsIgnoreCase(name)) return t;
    }
    throw error(where + ", unknown type '" + name + "'");
  }

  private static String text(JsonObject o, String member, String where) {
    if (o.get(member) instanceof JsonString s) return s.value();
    throw error(where + ", " + member + " must be a string");
  }

  private static boolean flag(JsonObject o, String member, String where) {
    if (!o.has(member)) return false;
    if (o.get(member) instanceof JsonBoolean b) return b.value();
    throw error(where + ", " + member + " must be true or false");
  }

  private static long number(JsonObject o, String member, String where) {
    if (o.get(member) instanceof dev.jdal.json.JsonNumber n && n.canConvertToInt()) {
      return Long.parseLong(n.text());
    }
    throw error(where + ", " + member + " must be a whole number");
  }

  private static JdalException error(String message) {
    return new JdalException("Schema: " + message);
  }

  /**
   * Creates the layers in {@code dst}, empty.
   *
   * @return the layers
   * @throws JdalException if the dataset cannot create layers, or has one of these already
   */
  public List<Layer> create(Dataset dst) {
    if (!dst.canCreateLayers()) {
      throw new JdalException("Driver " + dst.driver().name() + " cannot create layers");
    }
    var out = new ArrayList<Layer>();
    for (LayerSchema layer : layers) {
      var options = new LinkedHashMap<String, String>();
      if (layer.id() != null) options.put("FID", layer.id());
      if (layer.description() != null) options.put("DESCRIPTION", layer.description());
      if (!layer.type().geomFields().isEmpty()) {
        options.put("GEOMETRY_NAME", layer.type().geomFields().getFirst().name());
      }
      out.add(dst.createLayer(layer.type(), options));
    }
    return out;
  }
}
