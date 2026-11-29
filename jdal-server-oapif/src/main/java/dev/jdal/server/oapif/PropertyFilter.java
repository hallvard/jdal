package dev.jdal.server.oapif;

import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parameters named after properties ({@code items?name=Oslo}), turned into an OGR SQL condition:
 * equality, all of them together. As in OGR SQL, strings are compared without regard to case.
 */
final class PropertyFilter {

  private PropertyFilter() {}

  /** Lists and binary values cannot be compared with a parameter. */
  static boolean filterable(FieldDefn field) {
    return !field.type().isList() && field.type() != FieldType.BINARY;
  }

  /** The condition for {@code values} (property name to text), or null if there are none. */
  static String where(FeatureType type, Map<String, String> values) {
    List<String> conditions = new ArrayList<>();
    values.forEach(
        (name, value) -> {
          FieldDefn field = type.fields().get(type.requireFieldIndex(name));
          String quoted = field.name().replace("\\", "\\\\").replace("\"", "\\\"");
          conditions.add("\"" + quoted + "\" = " + literal(field, value));
        });
    return conditions.isEmpty() ? null : String.join(" AND ", conditions);
  }

  /** The values of text fields, by the fields' names. */
  static Map<String, String> texts(FeatureType type, Map<String, String> values) {
    var out = new LinkedHashMap<String, String>();
    values.forEach(
        (name, value) -> {
          FieldDefn field = type.fields().get(type.requireFieldIndex(name));
          if (field.type() == FieldType.STRING) out.put(field.name(), value);
        });
    return out;
  }

  private static String literal(FieldDefn field, String value) {
    if (field.subType() == FieldSubType.BOOLEAN) {
      if (value.equalsIgnoreCase("true") || value.equals("1")) return "1";
      if (value.equalsIgnoreCase("false") || value.equals("0")) return "0";
      throw invalid(field, value);
    }
    try {
      switch (field.type()) {
        case INTEGER, INTEGER64 -> {
          return Long.toString(Long.parseLong(value));
        }
        case REAL -> {
          double d = Double.parseDouble(value);
          if (!Double.isFinite(d)) throw invalid(field, value);
          return Double.toString(d);
        }
        case DATE -> LocalDate.parse(value);
        case TIME -> LocalTime.parse(value);
        case DATETIME -> {
          if (value.endsWith("Z") || value.lastIndexOf('+') > 10 || value.lastIndexOf('-') > 10) {
            OffsetDateTime.parse(value);
          } else {
            LocalDateTime.parse(value);
          }
        }
        default -> {}
      }
    } catch (NumberFormatException | DateTimeParseException e) {
      throw invalid(field, value);
    }
    return "'" + value.replace("'", "''") + "'";
  }

  private static ApiException invalid(FieldDefn field, String value) {
    return ApiException.badParameter(
        "Not a value of " + field.name() + " (" + field.type().displayName() + "): " + value);
  }
}
