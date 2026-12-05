package dev.jdal.styling.maplibre;

import dev.jdal.core.JdalException;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonException;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonValue;
import dev.jdal.styling.Converted;
import dev.jdal.styling.StyleFormat;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.WriteOptions;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** MapLibre (and Mapbox GL) style JSON. */
public final class MapLibreFormat implements StyleFormat {

  @Override
  public String name() {
    return "maplibre";
  }

  @Override
  public List<String> mediaTypes() {
    return List.of("application/vnd.mapbox.style+json");
  }

  @Override
  public boolean identify(byte[] data, String path) {
    int i = data.length > 2 && data[0] == (byte) 0xef ? 3 : 0;
    while (i < data.length && Character.isWhitespace(data[i])) i++;
    if (i >= data.length || data[i] != '{') return false;
    try {
      JsonValue style = parse(data);
      return style.path("version") instanceof JsonNumber && style.path("layers") instanceof JsonArray;
    } catch (JsonException e) {
      return false;
    }
  }

  private static JsonValue parse(byte[] data) {
    String text = new String(data, StandardCharsets.UTF_8);
    return Json.parse(text.startsWith("\ufeff") ? text.substring(1) : text);
  }

  @Override
  public Converted<StyleSheet> read(byte[] data, String path) {
    return read(data, path, 0);
  }

  @Override
  public Converted<StyleSheet> read(byte[] data, String path, double latitude) {
    try {
      return new MapLibreReader(latitude).read(parse(data), path);
    } catch (JsonException e) {
      throw new JdalException("Not a MapLibre style: " + e.getMessage());
    }
  }

  @Override
  public Converted<byte[]> write(StyleSheet style, WriteOptions options) {
    return new MapLibreWriter(style, options).write();
  }
}
