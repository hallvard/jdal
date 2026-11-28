package dev.jdal.driver.geojson;

import dev.jdal.core.JdalException;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.ObjectDefn;
import dev.jdal.feature.ObjectPart;
import dev.jdal.json.*;
import dev.jdal.srs.SpatialReference;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.io.Writer;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes a FeatureCollection, one feature per line. Output is strict JSON: NaN or infinite
 * attribute values are written as null; NaN or infinite coordinates are an error.
 */
final class GeoJsonWriter {

  private GeoJsonWriter() {}

  static void write(String file, FeatureType type, List<Feature> features) {
    try (Writer w = Vsi.global().newWriter(file)) {
      w.write("{\n\"type\": \"FeatureCollection\",\n\"name\": ");
      w.write(Json.quote(type.name()));
      w.write(",\n");
      SpatialReference srs = type.srs();
      if (srs != null && srs.epsg() > 0 && srs.epsg() != 4326) {
        w.write(
            "\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::"
                + srs.epsg()
                + "\" } },\n");
      }
      w.write("\"features\": [\n");
      for (int i = 0; i < features.size(); i++) {
        Json.writeTo(toJson(features.get(i)), w);
        w.write(i + 1 < features.size() ? ",\n" : "\n");
      }
      w.write("]\n}\n");
    } catch (IOException e) {
      throw new JdalException("Cannot write " + file + ": " + e.getMessage(), e);
    } catch (IllegalArgumentException e) {
      throw new JdalException("Cannot write GeoJSON: " + e.getMessage(), e);
    }
  }

  static JsonObject toJson(Feature f) {
    JsonObject.Builder props = JsonObject.builder();
    List<FieldDefn> fields = f.type().fields();
    Map<String, ObjectDefn> objects = new HashMap<>(); // by the fields that make them up
    for (ObjectDefn o : f.type().objects()) o.fieldNames().forEach(n -> objects.put(n, o));
    Set<ObjectDefn> written = new HashSet<>();
    for (int i = 0; i < fields.size(); i++) {
      FieldDefn d = fields.get(i);
      ObjectDefn object = objects.get(d.name());
      // an object is written where its first field is
      if (object == null) props.put(d.name(), property(f, i));
      else if (written.add(object)) props.put(object.name(), object(f, object));
    }
    JsonObject.Builder o = JsonObject.builder().put("type", "Feature");
    if (f.hasFid()) o.put("id", f.fid());
    o.put("properties", props.build());
    o.put(
        "geometry", f.geometry() == null ? JsonNull.INSTANCE : GeoJsonGeometry.write(f.geometry()));
    return o.build();
  }

  private static JsonValue property(Feature f, int i) {
    Object v = f.get(i);
    return v == null ? JsonNull.INSTANCE : value(f.type().fields().get(i), v);
  }

  /** The object, or null if none of its members has a value. */
  private static JsonValue object(Feature f, ObjectDefn object) {
    JsonObject.Builder out = JsonObject.builder();
    boolean empty = true;
    for (ObjectPart part : object.parts()) {
      JsonValue v =
          switch (part) {
            case ObjectDefn.Member m -> property(f, f.type().requireFieldIndex(m.field()));
            case ObjectDefn o -> object(f, o);
          };
      empty &= v == JsonNull.INSTANCE;
      out.put(part.name(), v);
    }
    return empty ? JsonNull.INSTANCE : out.build();
  }

  private static JsonValue value(FieldDefn d, Object v) {
    if (d.subType() == FieldSubType.BOOLEAN) return booleans(v);
    if (d.subType() == FieldSubType.JSON) {
      try {
        return Json.parse(v.toString());
      } catch (JsonException e) {
        return JsonString.of(v.toString());
      }
    }
    return convert(v);
  }

  private static JsonValue booleans(Object v) {
    if (v instanceof List<?> l) {
      List<JsonValue> out = new ArrayList<>();
      for (Object e : l) out.add(booleans(e));
      return new JsonArray(out);
    }
    return JsonBoolean.of(((Number) v).intValue() != 0);
  }

  private static JsonValue convert(Object v) {
    return switch (v) {
      case byte[] b -> JsonString.of(java.util.HexFormat.of().formatHex(b));
      case Double dv when !Double.isFinite(dv) -> JsonNull.INSTANCE;
      case List<?> l -> new JsonArray(l.stream().map(GeoJsonWriter::convert).toList());
      // toString() of java.time leaves out zero seconds, which RFC 3339 requires
      case OffsetDateTime t -> JsonString.of(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(t));
      case LocalDateTime t -> JsonString.of(DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(t));
      case LocalTime t -> JsonString.of(DateTimeFormatter.ISO_LOCAL_TIME.format(t));
      default -> Json.of(v);
    };
  }
}
