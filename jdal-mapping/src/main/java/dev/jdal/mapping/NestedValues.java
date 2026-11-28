package dev.jdal.mapping;

import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import dev.jdal.feature.FieldValues;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonBoolean;
import dev.jdal.json.JsonException;
import dev.jdal.json.JsonNull;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import java.util.ArrayList;
import java.util.List;

/** Takes the values of a datatype's members out of a field that holds the object as JSON. */
final class NestedValues {

  private NestedValues() {}

  /**
   * The object that {@code value} holds, or {@link JsonNull} if there is none.
   *
   * @throws IllegalArgumentException if it is something else than an object
   */
  static JsonValue parse(Object value) {
    if (value == null || value.toString().isBlank()) return JsonNull.INSTANCE;
    JsonValue json;
    try {
      json = Json.parse(value.toString());
    } catch (JsonException e) {
      throw new IllegalArgumentException("not JSON: " + value, e);
    }
    if (json instanceof JsonObject || json.isNull()) return json;
    throw new IllegalArgumentException("not an object: " + value);
  }

  /**
   * The value of the member at {@code path}, as a value of {@code field}; null if the object or one
   * on the way does not have it.
   *
   * @throws IllegalArgumentException if a value does not fit its declared type
   */
  static Object member(JsonValue object, List<String> path, FieldDefn field) {
    JsonValue v = object;
    for (String name : path) {
      if (v.isNull()) return null;
      if (!(v instanceof JsonObject o)) {
        throw new IllegalArgumentException("'" + name + "' is looked for in " + v.toJson());
      }
      v = get(o, name);
    }
    if (v.isNull()) return null;
    if (field.type().isList()) {
      if (!(v instanceof JsonArray a)) throw misfit(v, field);
      FieldType element =
          switch (field.type()) {
            case INTEGER_LIST -> FieldType.INTEGER;
            case INTEGER64_LIST -> FieldType.INTEGER64;
            case REAL_LIST -> FieldType.REAL;
            default -> FieldType.STRING;
          };
      List<Object> out = new ArrayList<>();
      for (JsonValue e : a) out.add(e.isNull() ? null : scalar(e, field, element));
      return out;
    }
    return scalar(v, field, field.type());
  }

  /** The member of that name, else of that name ignoring case, else null. */
  private static JsonValue get(JsonObject o, String name) {
    if (o.has(name)) return o.get(name);
    return o.members().entrySet().stream()
        .filter(e -> e.getKey().equalsIgnoreCase(name))
        .map(java.util.Map.Entry::getValue)
        .findFirst()
        .orElse(JsonNull.INSTANCE);
  }

  private static Object scalar(JsonValue v, FieldDefn field, FieldType type) {
    boolean bool = field.subType() == FieldSubType.BOOLEAN;
    Object out =
        switch (type) {
          case STRING ->
              v instanceof JsonString s
                  ? s.value()
                  : v instanceof JsonNumber || v instanceof JsonBoolean ? v.toJson() : null;
          case INTEGER ->
              bool
                  ? v instanceof JsonBoolean b ? (Integer) (b.value() ? 1 : 0) : null
                  : v instanceof JsonNumber n && n.canConvertToInt() ? n.intValue() : null;
          case INTEGER64 ->
              v instanceof JsonNumber n && n.canConvertToLong() ? n.longValue() : null;
          case REAL -> v instanceof JsonNumber n ? n.doubleValue() : null;
          case DATE, TIME, DATETIME -> v instanceof JsonString s ? date(s.value(), field) : null;
          default -> null;
        };
    if (out == null) throw misfit(v, field);
    return out;
  }

  private static Object date(String text, FieldDefn field) {
    try {
      return FieldValues.coerce(field, text);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static IllegalArgumentException misfit(JsonValue v, FieldDefn field) {
    return new IllegalArgumentException(
        v.toJson() + " is not a " + field.type().displayName() + " (" + field.name() + ")");
  }
}
