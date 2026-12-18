package dev.jdal.mapping;

import dev.jdal.core.Dataset;
import dev.jdal.core.JdalException;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldDomain;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonException;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Configured names for the layers and fields of a source, and a selection of its fields:
 *
 * <pre>
 * {"layers": {"veg": {"name": "roads",
 *                     "fields": {"vnavn": "name", "vkat": "category"},
 *                     "drop": ["internal_note"]}}}
 * </pre>
 *
 * Layers and fields are given by the source's names (matched ignoring case). A layer may have
 * either {@code drop}, the fields to leave out, or {@code keep}, the only fields to include; the
 * latter also leaves out fields that the source gets later. Otherwise, what is not mentioned is kept
 * as it is.
 *
 * <p>Fields can be collected into embedded objects, whose members a declared datatype names:
 *
 * <pre>
 * {"datatypes": {"Identifikasjon": ["lokalId", "navnerom", "versjonId"]},
 *  "layers": {"veg": {"collect": {
 *      "identifikasjon": {"type": "Identifikasjon", "prefix": "ident_"}}}}}
 * </pre>
 *
 * <p>A field that holds such an object as JSON, as nested GeoJSON properties are read, can be taken
 * as the object again, or flattened into fields of its own:
 *
 * <pre>
 * {"layers": {"veg": {"nested": {"identifikasjon": "Identifikasjon"}}}}
 * {"layers": {"veg": {"flatten": {
 *     "identifikasjon": {"type": "Identifikasjon", "prefix": "ident_"}}}}}
 * </pre>
 *
 * <p>Codelists name the codes that values come from; a layer says which fields use them, and a
 * datatype member can have one as its type:
 *
 * <pre>
 * {"codelists": {"Vegkategori": {"E": "Europaveg", "R": "Riksveg"}, "Status": ["P", "G"]},
 *  "layers": {"veg": {"codelists": {"vkat": "Vegkategori"}}}}
 * </pre>
 *
 * <p>They describe the data: values that are not among the codes are kept.
 *
 * <p>A layer can have fields that the source does not, whose values a {@link ValueProvider} makes.
 * The provider is named by the only member of the field's entry, its argument is the value; they
 * read fields of the source, whether the view keeps them or not:
 *
 * <pre>
 * {"layers": {"brønn": {"provide": {
 *     "rapport": {"template": "https://example.org/faktaark?nummer={brønnNr}"},
 *     "sted": {"template": "{kommune:upper} ({nummer})"}}}}}
 * </pre>
 *
 * <p>The new fields are text, last in the layer, and read-only like the rest of a view. A field
 * with the name of a source field takes its place, in the same position, and its template can read
 * the stored value: {@code "lokalId": {"template": "{lokalId:unbrace}"}} serves the identifier
 * without the braces that it is stored with. {@code "convert": {"lokalId": "unbrace"}} says the
 * same, and needs a text field; a chain of modifiers is written {@code "unbrace:lower"}. A filter or
 * lookup on a field that is one source field with modifiers only looks for the stored values that
 * can give it, if each modifier can tell (see {@link TemplateModifier#invert}).
 *
 * <p>{@code "geometry": "posisjon"} chooses among several geometry columns of a table.
 *
 * <p>{@code "id": "lokalid"} names the field that identifies the features of a layer, e.g. in the
 * URLs of a server; see {@link dev.jdal.core.Layer#idField()}.
 *
 * @param datatypes members by datatype name
 * @param codelists by name
 * @param layers per source layer name
 */
public record Mapping(
    Map<String, List<DatatypeMember>> datatypes,
    Map<String, FieldDomain> codelists,
    Map<String, LayerMapping> layers) {

  /**
   * @param name the name of the member
   * @param type the datatype of a member that is itself an object, the name of a field type
   *     ({@code Integer}, {@code Real}, {@code Boolean}, {@code Date}, {@code StringList}, ...), or
   *     null for {@code String}; field types matter when the values are read from JSON
   */
  public record DatatypeMember(String name, String type) {}

  /**
   * How fields are collected into one property.
   *
   * @param type the datatype, or null if {@code from} names the members
   * @param prefix of the source fields' names, followed by the member's; null for the property's
   *     name and {@code _}
   * @param from source field by member ({@code a.b} for a member of a nested datatype), for members
   *     whose field is not called prefix + member
   */
  public record Collect(String type, String prefix, Map<String, String> from) {
    public Collect {
      from = Collections.unmodifiableMap(new LinkedHashMap<>(from));
    }
  }

  /**
   * How a field that holds an object as JSON is split into fields.
   *
   * @param type the datatype of the object
   * @param prefix of the new fields' names, followed by the member's; null for the field's name and
   *     {@code _}
   */
  public record Flatten(String type, String prefix) {}

  /**
   * How a field that the source does not have gets its values.
   *
   * @param provider the key of a {@link ValueProvider}
   * @param argument what the provider needs, e.g. the template
   * @param convert whether it came from {@code convert}: the field must be text, and is the source
   *     field of that name with its values changed
   */
  public record Provide(String provider, String argument, boolean convert) {
    public Provide(String provider, String argument) {
      this(provider, argument, false);
    }
  }

  /**
   * @param name the new layer name, or null to keep it
   * @param fields new names by source field name
   * @param keep the only source fields that the view has, or null for all but the dropped ones
   * @param drop source fields that the view does not have; empty if {@code keep} is given
   * @param collect embedded objects by property name
   * @param nested datatype of the source fields that hold an object as JSON
   * @param flatten source fields that hold an object as JSON and are split into fields
   * @param codelists the codelist of source fields
   * @param id the source field whose value identifies a feature, or null to keep what the source
   *     says
   * @param geometry the geometry column to use of a source layer that has several, or null
   * @param provide the provided fields by name, in order
   */
  public record LayerMapping(
      String name,
      Map<String, String> fields,
      Set<String> keep,
      Set<String> drop,
      Map<String, Collect> collect,
      Map<String, String> nested,
      Map<String, Flatten> flatten,
      Map<String, String> codelists,
      String id,
      String geometry,
      Map<String, Provide> provide) {
    public LayerMapping {
      provide = Collections.unmodifiableMap(new LinkedHashMap<>(provide));
      provide.keySet().forEach(Mapping::noDot);
      codelists = ignoringCase(codelists);
      for (String field : codelists.keySet()) {
        if (nested.keySet().stream().anyMatch(field::equalsIgnoreCase)
            || flatten.keySet().stream().anyMatch(field::equalsIgnoreCase)) {
          throw error("field '" + field + "' is split: give its members the codelists");
        }
        if (keep != null
            ? keep.stream().noneMatch(field::equalsIgnoreCase)
            : drop.stream().anyMatch(field::equalsIgnoreCase)) {
          throw error("field '" + field + "' has a codelist but is left out");
        }
      }
      collect = Collections.unmodifiableMap(new LinkedHashMap<>(collect));
      nested = ignoringCase(nested);
      flatten = ignoringCase(flatten);
      for (String field : flatten.keySet()) {
        if (nested.containsKey(field)) {
          throw error("field '" + field + "' is both nested and flattened");
        }
      }
      fields = ignoringCase(fields);
      keep = keep == null ? null : names(keep);
      drop = names(drop);
      if (keep != null && !drop.isEmpty()) throw error("a layer has either keep or drop, not both");
      for (String field : flatten.keySet()) {
        if (fields.containsKey(field)) {
          throw error("field '" + field + "' is both renamed and flattened; use the prefix");
        }
      }
      for (var split : List.of(nested.keySet(), flatten.keySet())) {
        for (String field : split) {
          if (keep != null ? !keep.contains(field) : drop.contains(field)) {
            throw error("field '" + field + "' is split but left out");
          }
        }
      }
      for (String field : fields.keySet()) {
        if (drop.contains(field)) throw error("field '" + field + "' is both renamed and dropped");
        if (keep != null && !keep.contains(field)) {
          throw error("field '" + field + "' is renamed but not kept");
        }
      }
    }

    /** Whether the view has the source field {@code field}. */
    boolean includes(String field) {
      return keep == null ? !drop.contains(field) : keep.contains(field);
    }

    private static Set<String> names(Set<String> names) {
      var out = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
      out.addAll(names);
      return Collections.unmodifiableSet(out);
    }
  }

  public Mapping {
    datatypes = ignoringCase(datatypes);
    codelists = ignoringCase(codelists);
    layers = ignoringCase(layers);
    for (String list : codelists.keySet()) {
      if (fieldType(list, "") != null || datatypes.containsKey(list)) {
        throw error("'" + list + "' is also a datatype or the name of a field type");
      }
    }
    for (String type : datatypes.keySet()) {
      if (fieldType(type, "") != null) throw error("'" + type + "' is the name of a field type");
      checkDatatype(datatypes, codelists.keySet(), type, new LinkedHashSet<>());
    }
    for (LayerMapping layer : layers.values()) {
      var used = new ArrayList<String>(layer.nested().values());
      layer.flatten().values().forEach(f -> used.add(f.type()));
      layer.collect().values().stream().map(Collect::type).filter(t -> t != null).forEach(used::add);
      for (String type : used) {
        if (!datatypes.containsKey(type)) throw error("no datatype '" + type + "'");
      }
      for (String list : layer.codelists().values()) {
        if (!codelists.containsKey(list)) throw error("no codelist '" + list + "'");
      }
    }
  }

  /** A field of the field type called {@code type}, or null if there is no such type. */
  static FieldDefn fieldType(String type, String field) {
    if (type == null) return FieldDefn.of(field, FieldType.STRING);
    if (type.equalsIgnoreCase("Boolean")) {
      return FieldDefn.of(field, FieldType.INTEGER, FieldSubType.BOOLEAN);
    }
    for (FieldType t : FieldType.values()) {
      if (t != FieldType.BINARY && t.displayName().equalsIgnoreCase(type)) {
        return FieldDefn.of(field, t);
      }
    }
    return null;
  }

  /** The codelist that is the type of the member, or null. */
  FieldDomain codelist(DatatypeMember member) {
    return member.type() == null ? null : codelists.get(member.type());
  }

  /** The field that holds a member read from JSON; a member with a codelist is text. */
  FieldDefn memberField(DatatypeMember member, String name) {
    FieldDomain list = codelist(member);
    return list != null
        ? FieldDefn.of(name, FieldType.STRING).withDomain(list)
        : fieldType(member.type(), name);
  }

  /** Whether the member is itself an object. */
  boolean isObject(DatatypeMember member) {
    return member.type() != null && datatypes.containsKey(member.type());
  }

  private static void checkDatatype(
      Map<String, List<DatatypeMember>> datatypes,
      Set<String> codelists,
      String type,
      Set<String> enclosing) {
    if (!datatypes.containsKey(type)) throw error("no datatype '" + type + "'");
    if (!enclosing.add(type)) throw error("datatype '" + type + "' contains itself");
    var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
    if (datatypes.get(type).isEmpty()) throw error("datatype '" + type + "' has no members");
    for (DatatypeMember m : datatypes.get(type)) {
      noDot(m.name());
      if (!names.add(m.name())) {
        throw error("datatype '" + type + "' has two members '" + m.name() + "'");
      }
      if (m.type() != null
          && fieldType(m.type(), m.name()) == null
          && codelists.stream().noneMatch(m.type()::equalsIgnoreCase)) {
        checkDatatype(datatypes, codelists, m.type(), enclosing);
      }
    }
    enclosing.remove(type);
  }

  /** The members of a datatype that hold values, as paths such as {@code a.b}. */
  List<String> memberPaths(String type) {
    List<String> out = new ArrayList<>();
    for (DatatypeMember m : datatypes.get(type)) {
      if (!isObject(m)) out.add(m.name());
      else memberPaths(m.type()).forEach(p -> out.add(m.name() + "." + p));
    }
    return out;
  }

  static void noDot(String name) {
    if (name.contains(".")) throw error("'" + name + "' cannot contain a dot");
  }

  private static <V> Map<String, V> ignoringCase(Map<String, V> map) {
    var out = new TreeMap<String, V>(String.CASE_INSENSITIVE_ORDER);
    map.forEach(
        (key, value) -> {
          if (out.put(key, value) != null) throw error("'" + key + "' is mapped twice");
        });
    return Collections.unmodifiableMap(out);
  }

  /** Reads a mapping file (any path that the virtual file system reads). */
  public static Mapping read(String path) {
    try {
      return parse(Vsi.global().readString(path));
    } catch (IOException e) {
      throw new JdalException("Cannot read mapping " + path + ": " + e.getMessage(), e);
    }
  }

  /** Parses the JSON form; unknown members are errors, so that typos do not go unnoticed. */
  public static Mapping parse(String json) {
    JsonValue value;
    try {
      value = Json.parse(json);
    } catch (JsonException e) {
      throw new JdalException("Mapping is not valid JSON: " + e.getMessage(), e);
    }
    JsonObject root = object(value, "the mapping");
    only(root, "the mapping", "datatypes", "codelists", "layers");
    var codelists = new TreeMap<String, FieldDomain>();
    if (root.has("codelists")) {
      object(root.get("codelists"), "codelists")
          .members()
          .forEach((list, v) -> codelists.put(list, codelist(list, v)));
    }
    var datatypes = new TreeMap<String, List<DatatypeMember>>();
    if (root.has("datatypes")) {
      object(root.get("datatypes"), "datatypes")
          .members()
          .forEach((type, v) -> datatypes.put(type, datatype(type, v)));
    }
    var layers = new TreeMap<String, LayerMapping>();
    if (root.has("layers")) {
      object(root.get("layers"), "layers")
          .members()
          .forEach((source, v) -> layers.put(source, layer(source, v)));
    }
    return new Mapping(datatypes, codelists, layers);
  }

  private static LayerMapping layer(String source, JsonValue value) {
    String where = "layer '" + source + "'";
    JsonObject o = object(value, where);
    only(o, where, "name", "fields", "keep", "drop", "collect", "nested", "flatten", "codelists", "id",
        "geometry", "provide", "convert");
    if (o.has("keep") && o.has("drop")) {
      throw error(where + " has either keep or drop, not both");
    }
    var fields = new TreeMap<String, String>();
    if (o.has("fields")) {
      object(o.get("fields"), where + ", fields")
          .members()
          .forEach((field, v) -> fields.put(field, name(v, where + ", field '" + field + "'")));
    }
    return new LayerMapping(
        o.has("name") ? name(o.get("name"), where + ", name") : null,
        fields,
        o.has("keep") ? list(o, "keep", where) : null,
        o.has("drop") ? list(o, "drop", where) : Set.of(),
        collect(o, where),
        names(o, "nested", where),
        flatten(o, where),
        names(o, "codelists", where),
        o.has("id") ? name(o.get("id"), where + ", id") : null,
        o.has("geometry") ? name(o.get("geometry"), where + ", geometry") : null,
        provide(o, where));
  }

  /** The conversions of {@code convert} are provided fields that take the place of the source's. */
  private static Map<String, Provide> provide(JsonObject layer, String where) {
    var out = provided(layer, where);
    if (!layer.has("convert")) return out;
    object(layer.get("convert"), where + ", convert")
        .members()
        .forEach(
            (field, value) -> {
              String at = where + ", convert '" + field + "'";
              if (!(value instanceof JsonString s) || s.value().isBlank()) {
                throw error(at + " must be the name of a modifier, e.g. \"unbrace\"");
              }
              if (out.keySet().stream().anyMatch(field::equalsIgnoreCase)) {
                throw error(at + " is also in provide");
              }
              out.put(field, new Provide("template", "{" + field + ":" + s.value() + "}", true));
            });
    return out;
  }

  private static Map<String, Provide> provided(JsonObject layer, String where) {
    var out = new LinkedHashMap<String, Provide>();
    if (!layer.has("provide")) return out;
    object(layer.get("provide"), where + ", provide")
        .members()
        .forEach(
            (field, value) -> {
              String at = where + ", provide '" + field + "'";
              JsonObject o = object(value, at);
              if (o.members().size() != 1) {
                throw error(at + " must name one provider, e.g. {\"template\": \"...\"}");
              }
              var member = o.members().entrySet().iterator().next();
              if (!(member.getValue() instanceof JsonString s)) {
                throw error(at + ", the argument of " + member.getKey() + " must be a string");
              }
              out.put(field, new Provide(member.getKey(), s.value()));
            });
    return out;
  }

  /** Either a list of codes, or an object with the label of each code. */
  private static FieldDomain codelist(String name, JsonValue value) {
    String where = "codelist '" + name + "'";
    var codes = new LinkedHashMap<String, String>();
    if (value instanceof JsonArray a) {
      for (JsonValue v : a) {
        if (codes.containsKey(code(v, where))) throw error(where + " has a code twice");
        codes.put(code(v, where), null);
      }
    } else if (value instanceof JsonObject o) {
      o.members()
          .forEach(
              (code, label) -> {
                if (!label.isNull() && !(label instanceof JsonString)) {
                  throw error(where + ", the label of '" + code + "' must be a string or null");
                }
                codes.put(code, label.asString(null));
              });
    } else {
      throw error(where + " must be an array of codes or an object of codes and labels");
    }
    if (codes.isEmpty()) throw error(where + " has no codes");
    return new FieldDomain(name, null, codes);
  }

  private static String code(JsonValue value, String where) {
    if (value instanceof JsonString s) return s.value();
    if (value instanceof JsonNumber n) return n.text();
    throw error(where + ", a code must be a string or a number");
  }

  /** A member of a layer that names something for some of its fields. */
  private static Map<String, String> names(JsonObject layer, String member, String where) {
    var out = new LinkedHashMap<String, String>();
    if (layer.has(member)) {
      object(layer.get(member), where + ", " + member)
          .members()
          .forEach(
              (field, v) -> out.put(field, name(v, where + ", " + member + " '" + field + "'")));
    }
    return out;
  }

  private static Map<String, Flatten> flatten(JsonObject layer, String where) {
    var out = new LinkedHashMap<String, Flatten>();
    if (!layer.has("flatten")) return out;
    object(layer.get("flatten"), where + ", flatten")
        .members()
        .forEach(
            (field, value) -> {
              String at = where + ", flatten '" + field + "'";
              JsonObject o = object(value, at);
              only(o, at, "type", "prefix");
              out.put(
                  field,
                  new Flatten(name(o.path("type"), at + ", type"), prefix(o, at)));
            });
    return out;
  }

  /** The prefix, which may be empty, or null if none is given. */
  private static String prefix(JsonObject o, String where) {
    if (!o.has("prefix")) return null;
    if (o.get("prefix") instanceof JsonString s) return s.value();
    throw error(where + ", prefix must be a string");
  }

  private static List<DatatypeMember> datatype(String type, JsonValue value) {
    String where = "datatype '" + type + "'";
    if (!(value instanceof JsonArray a)) throw error(where + " must be an array of members");
    var out = new ArrayList<DatatypeMember>();
    for (JsonValue v : a) {
      if (v instanceof JsonObject o) {
        only(o, "a member of " + where, "name", "type");
        out.add(
            new DatatypeMember(
                name(o.path("name"), where + ", member name"),
                o.has("type") ? name(o.get("type"), where + ", member type") : null));
      } else {
        out.add(new DatatypeMember(name(v, where + ", a member"), null));
      }
    }
    return out;
  }

  private static Map<String, Collect> collect(JsonObject layer, String where) {
    var out = new LinkedHashMap<String, Collect>();
    if (!layer.has("collect")) return out;
    object(layer.get("collect"), where + ", collect")
        .members()
        .forEach(
            (property, value) -> {
              noDot(property);
              String at = where + ", collect '" + property + "'";
              JsonObject o = object(value, at);
              only(o, at, "type", "prefix", "from");
              var from = new LinkedHashMap<String, String>();
              if (o.has("from")) {
                object(o.get("from"), at + ", from")
                    .members()
                    .forEach((member, v) -> from.put(member, name(v, at + ", " + member)));
              }
              String type = o.has("type") ? name(o.get("type"), at + ", type") : null;
              if (type == null) {
                if (from.isEmpty()) throw error(at + " needs a type or from");
                if (o.has("prefix")) throw error(at + " needs a type to use a prefix");
                from.keySet().forEach(Mapping::noDot);
              }
              out.put(property, new Collect(type, prefix(o, at), from));
            });
    return out;
  }

  private static Set<String> list(JsonObject o, String member, String where) {
    if (!(o.get(member) instanceof JsonArray a)) {
      throw error(where + ", " + member + " must be an array");
    }
    var out = new LinkedHashSet<String>();
    a.forEach(v -> out.add(name(v, where + ", a field in " + member)));
    return out;
  }

  private static JsonObject object(JsonValue value, String where) {
    if (value instanceof JsonObject o) return o;
    throw error(where + " must be an object");
  }

  private static String name(JsonValue value, String where) {
    if (value instanceof JsonString s && !s.value().isBlank()) return s.value();
    throw error(where + " must be a non-empty string");
  }

  private static void only(JsonObject o, String where, String... allowed) {
    for (String member : o.members().keySet()) {
      if (!List.of(allowed).contains(member)) {
        throw error(
            "unknown member '"
                + member
                + "' in "
                + where
                + " (expected "
                + String.join(", ", allowed)
                + ")");
      }
    }
  }

  static JdalException error(String message) {
    return new JdalException("Mapping: " + message);
  }

  /**
   * A read-only view of {@code source} with the mapped names, the selected fields and the
   * collected objects. Closing the view closes the source.
   *
   * @throws JdalException if the mapping names a layer or field that the source does not have, or
   *     gives two of them the same name; the source is then left open
   */
  public Dataset apply(Dataset source) {
    return new MappedDataset(source, this);
  }
}
