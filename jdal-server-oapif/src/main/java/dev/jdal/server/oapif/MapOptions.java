package dev.jdal.server.oapif;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How features are shown as maps.
 *
 * @param styles style files (SLD or MapLibre, any path the virtual file system reads) by collection,
 *     then by the name clients choose them by; the first of a collection is its default
 * @param background the address of the background tiles of the HTML view, with {@code {z}}, {@code
 *     {x}} and {@code {y}}, in Web Mercator; null for none. It is the browser that asks for them.
 * @param attribution who the background is by, shown on the map
 */
public record MapOptions(
    Map<String, Map<String, String>> styles, String background, String attribution) {

  /** No styles of its own, over OpenStreetMap, whose tile usage policy applies. */
  public static final MapOptions DEFAULT =
      new MapOptions(
          Map.of(),
          "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
          "© OpenStreetMap contributors");

  public MapOptions {
    var copy = new LinkedHashMap<String, Map<String, String>>();
    styles.forEach((k, v) -> copy.put(k, Collections.unmodifiableMap(new LinkedHashMap<>(v))));
    styles = Collections.unmodifiableMap(copy);
  }

  public MapOptions withStyles(Map<String, Map<String, String>> value) {
    return new MapOptions(value, background, attribution);
  }

  public MapOptions withBackground(String url, String by) {
    return new MapOptions(styles, url, by);
  }
}
