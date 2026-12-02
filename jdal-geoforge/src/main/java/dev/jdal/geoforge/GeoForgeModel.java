package dev.jdal.geoforge;

import dev.jdal.core.JdalException;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonBoolean;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A GeoForge model as the GeoForge compiler writes it ({@code .geoforge.json}): the types of a
 * model and of the models it imports, by qualified name. A type has the tags of its namespace too,
 * unless it sets them itself. The files that a model refers to are found
 * next to it, as {@code <sourceFile>.json}.
 */
public final class GeoForgeModel {

  /** What kind of type this is. */
  public enum Kind {
    /** A type of features. */
    FEATURE,
    DATATYPE,
    BUILTIN,
    CODELIST
  }

  /** The role of a property. */
  public enum PropertyKind {
    ID,
    GEOMETRY,
    /** A relation to what belongs to this feature. */
    CHILD,
    /** A relation to what this feature belongs to. */
    PARENT,
    /** A property written without a keyword. */
    PLAIN
  }

  /**
   * A tagged value. A tag without a value is {@code true}, and {@code false} when it was removed
   * with {@code -}.
   *
   * @param value a {@link Boolean}, a {@link String} or a {@link Double}
   */
  public record Tag(String name, Object value) {}

  /**
   * @param type the qualified name of the type
   * @param lower fewest values
   * @param upper most values; -1 for any number
   */
  public record Property(
      String name,
      String description,
      List<Tag> tags,
      PropertyKind kind,
      String type,
      int lower,
      int upper) {

    public boolean many() {
      return upper < 0 || upper > 1;
    }

    public boolean required() {
      return lower > 0;
    }
  }

  /**
   * @param qname the qualified name, with dots
   * @param superType the qualified name of the type this one extends, or null
   * @param params the parameters of a builtin type ({@code base}, {@code unit}, ...)
   * @param items the names of the values of a code list
   */
  public record Type(
      Kind kind,
      String qname,
      String name,
      String description,
      List<Tag> tags,
      boolean isAbstract,
      String superType,
      List<Property> properties,
      Map<String, String> params,
      List<String> items) {}

  private final Map<String, Type> types = new LinkedHashMap<>();
  private final Path root;

  private GeoForgeModel(Path root) {
    this.root = root;
  }

  /** Reads the model in {@code file} and what it refers to. */
  public static GeoForgeModel read(Path file) {
    GeoForgeModel model = new GeoForgeModel(file);
    Set<Path> read = new LinkedHashSet<>();
    List<Path> todo = new ArrayList<>(List.of(file.toAbsolutePath().normalize()));
    while (!todo.isEmpty()) {
      Path next = todo.removeFirst();
      if (!read.add(next)) continue;
      model.load(next, todo);
    }
    return model;
  }

  private void load(Path file, List<Path> todo) {
    JsonValue json;
    try {
      json = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new JdalException("Cannot read the model " + file + ": " + e.getMessage());
    }
    if (!(json instanceof JsonObject o)) {
      throw new JdalException("The model " + file + " must be an object");
    }
    namespace(o, file, todo);
  }

  /** The types of a namespace, with the tags of the namespace for what they do not tag. */
  private void namespace(JsonObject o, Path file, List<Path> todo) {
    if (!(o.path("types") instanceof JsonArray list)) return;
    List<Tag> inherited = tags(o);
    for (JsonValue v : list) {
      if (!(v instanceof JsonObject t)) continue;
      if (t.has("types")) {
        namespace(t, file, todo);
        continue;
      }
      Type type = type(t, file, todo);
      List<Tag> all = new ArrayList<>(type.tags());
      for (Tag tag : inherited) {
        if (type.tags().stream().noneMatch(own -> own.name().equals(tag.name()))) all.add(tag);
      }
      types.putIfAbsent(
          type.qname(),
          new Type(
              type.kind(),
              type.qname(),
              type.name(),
              type.description(),
              List.copyOf(all),
              type.isAbstract(),
              type.superType(),
              type.properties(),
              type.params(),
              type.items()));
    }
  }

  private Type type(JsonObject t, Path file, List<Path> todo) {
    Kind kind =
        switch (text(t, "elementType")) {
          case "layerType" -> Kind.FEATURE;
          case "dataType" -> Kind.DATATYPE;
          case "builtinType" -> Kind.BUILTIN;
          case "codeListType" -> Kind.CODELIST;
          default -> throw new JdalException("Unknown element type in " + file + ": " + t);
        };
    List<String> qname = names(t.path("name"));
    String superType = null;
    if (t.path("superType") instanceof JsonObject s) superType = ref(s, file, todo);
    List<Property> properties = new ArrayList<>();
    if (t.path("properties") instanceof JsonArray list) {
      for (JsonValue v : list) properties.add(property((JsonObject) v, file, todo));
    }
    Map<String, String> params = new LinkedHashMap<>();
    if (t.path("params") instanceof JsonArray list) {
      for (JsonValue v : list) {
        JsonObject p = (JsonObject) v;
        params.put(text(p, "name"), p.has("value") ? scalar(p.get("value")).toString() : "");
      }
    }
    List<String> items = new ArrayList<>();
    if (t.path("items") instanceof JsonArray list) {
      for (JsonValue v : list) items.add(names(((JsonObject) v).path("name")).getLast());
    }
    return new Type(
        kind,
        String.join(".", qname),
        qname.getLast(),
        optional(t, "description"),
        tags(t),
        t.path("abstract") instanceof JsonBoolean b && b.value(),
        superType,
        properties,
        params,
        items);
  }

  private Property property(JsonObject p, Path file, List<Path> todo) {
    PropertyKind kind =
        p.has("kind")
            ? switch (text(p, "kind")) {
              case "id" -> PropertyKind.ID;
              case "geometry" -> PropertyKind.GEOMETRY;
              case "containment" -> PropertyKind.CHILD;
              case "container" -> PropertyKind.PARENT;
              default -> throw new JdalException("Unknown property kind in " + file + ": " + p);
            }
            : PropertyKind.PLAIN;
    JsonObject m = (JsonObject) p.get("multiplicity");
    return new Property(
        names(p.path("name")).getLast(),
        optional(p, "description"),
        tags(p),
        kind,
        ref((JsonObject) p.get("type"), file, todo),
        Integer.parseInt(((JsonNumber) m.get("lower")).text()),
        Integer.parseInt(((JsonNumber) m.get("upper")).text()));
  }

  /** The qualified name of a reference, and the file it needs, if it is not read yet. */
  private String ref(JsonObject r, Path file, List<Path> todo) {
    if (r.has("sourceFile")) {
      todo.add(file.resolveSibling(text(r, "sourceFile") + ".json").toAbsolutePath().normalize());
    }
    return String.join(".", names(r.path("qName")));
  }

  private static List<Tag> tags(JsonObject o) {
    List<Tag> out = new ArrayList<>();
    if (o.path("tags") instanceof JsonArray list) {
      for (JsonValue v : list) {
        JsonObject t = (JsonObject) v;
        out.add(new Tag(text(t, "name"), t.has("value") ? scalar(t.get("value")) : Boolean.TRUE));
      }
    }
    return List.copyOf(out);
  }

  private static Object scalar(JsonValue v) {
    return switch (v) {
      case JsonBoolean b -> b.value();
      case JsonString s -> s.value();
      case JsonNumber n -> Double.parseDouble(n.text());
      default -> throw new JdalException("A tag value must be a string, a number or a boolean");
    };
  }

  private static List<String> names(JsonValue v) {
    List<String> out = new ArrayList<>();
    if (v instanceof JsonArray a) for (JsonValue e : a) out.add(((JsonString) e).value());
    return out;
  }

  private static String text(JsonObject o, String name) {
    if (o.path(name) instanceof JsonString s) return s.value();
    throw new JdalException("Expected '" + name + "' in " + o);
  }

  private static String optional(JsonObject o, String name) {
    return o.path(name) instanceof JsonString s ? s.value() : null;
  }

  /** The file the model was read from. */
  public Path root() {
    return root;
  }

  /** All types, in the order they were read. */
  public List<Type> types() {
    return List.copyOf(types.values());
  }

  /** The type with this qualified name, or null. */
  public Type type(String qname) {
    return types.get(qname);
  }

  /** The type that a property has, or null if the model does not say. */
  public Type typeOf(Property property) {
    return types.get(property.type());
  }

  /** The type and the types it extends, the most distant first. */
  public List<Type> chain(Type type) {
    List<Type> out = new ArrayList<>();
    for (Type t = type; t != null; t = t.superType() == null ? null : types.get(t.superType())) {
      if (out.contains(t)) throw new JdalException("The type " + t.qname() + " extends itself");
      out.addFirst(t);
    }
    return out;
  }

  /** The properties of a type, with those it inherits first. */
  public List<Property> properties(Type type) {
    return chain(type).stream().flatMap(t -> t.properties().stream()).toList();
  }

  /** Whether {@code type} is, or extends, the type {@code qname}. */
  public boolean isA(Type type, String qname) {
    return chain(type).stream().anyMatch(t -> t.qname().equals(qname));
  }

  /** The value of a flag tag: {@code +name}, {@code -name}, or {@code $name="false"}; else null. */
  public static Boolean flag(List<Tag> tags, String name) {
    for (Tag t : tags) {
      if (!t.name().equals(name)) continue;
      if (t.value() instanceof Boolean b) return b;
      if (t.value() instanceof String s) {
        if (s.equalsIgnoreCase("true")) return true;
        if (s.equalsIgnoreCase("false")) return false;
      }
      throw new JdalException("The tag " + name + " must be true or false, not " + t.value());
    }
    return null;
  }

  /** The text of a tag, or null if there is none or it is a flag. */
  public static String text(List<Tag> tags, String name) {
    for (Tag t : tags) {
      if (t.name().equals(name) && t.value() instanceof String s) return s;
    }
    return null;
  }
}
