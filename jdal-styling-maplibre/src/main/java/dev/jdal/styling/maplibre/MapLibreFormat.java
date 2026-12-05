package dev.jdal.styling.maplibre;

import dev.jdal.styling.Converted;
import dev.jdal.styling.StyleFormat;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.WriteOptions;
import java.util.List;

/** MapLibre (and Mapbox GL) style JSON. Writing only, so far. */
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
  public Converted<byte[]> write(StyleSheet style, WriteOptions options) {
    return new MapLibreWriter(style, options).write();
  }
}
