package dev.jdal.server.oapif;

import dev.jdal.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** The HTML view of a collection, and the files it loads. */
final class MapPage {

  private static final String LEAFLET = "/META-INF/resources/webjars/leaflet/1.9.4/dist/";

  /** What can be asked for below {@code assets/}, and where it is. */
  private static final Map<String, String> ASSETS =
      Map.of(
          "map.js", "map.js",
          "map.css", "map.css",
          "leaflet/leaflet.js", LEAFLET + "leaflet.js",
          "leaflet/leaflet.css", LEAFLET + "leaflet.css",
          "leaflet/images/layers.png", LEAFLET + "images/layers.png",
          "leaflet/images/layers-2x.png", LEAFLET + "images/layers-2x.png",
          "leaflet/images/marker-icon.png", LEAFLET + "images/marker-icon.png",
          "leaflet/images/marker-icon-2x.png", LEAFLET + "images/marker-icon-2x.png",
          "leaflet/images/marker-shadow.png", LEAFLET + "images/marker-shadow.png");

  private MapPage() {}

  /** The file of that name, or null if there is none. */
  static Response asset(String name) {
    String resource = ASSETS.get(name);
    if (resource == null) return null;
    String type =
        name.endsWith(".js")
            ? "text/javascript;charset=utf-8"
            : name.endsWith(".css") ? "text/css;charset=utf-8" : "image/png";
    return Response.bytes(type, read(resource));
  }

  private static byte[] read(String resource) {
    try (InputStream in = MapPage.class.getResourceAsStream(resource)) {
      if (in == null) throw new IllegalStateException("Missing " + resource);
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * @param base the URL the API is mounted at
   * @param config what the script of the page is told
   */
  static String page(String base, String title, Map<String, Object> config, List<String> styles) {
    StringBuilder choices = new StringBuilder();
    for (String style : styles) {
      choices.append("<option>").append(escape(style)).append("</option>");
    }
    return new String(read("map.html"), StandardCharsets.UTF_8)
        .replace("{{assets}}", escape(base + "/assets"))
        .replace("{{styles}}", choices)
        // last, as data goes into them
        .replace("{{config}}", escape(Json.write(Json.of(config))))
        .replace("{{title}}", escape(title));
  }

  private static String escape(String s) {
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
        // so that data cannot be taken for a placeholder
        .replace("{", "&#123;");
  }
}
