package dev.jdal.styling.maplibre;

import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonValue;
import dev.jdal.vsi.Vsi;
import dev.jdal.vsi.VsiPath;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The images a style names: those jdal wrote into its metadata, and those of its sprite. Each
 * becomes a data URI; one of a sprite is an SVG showing its part of the sheet, so that no pixels
 * need to be read.
 */
final class Sprites {

  /** An image as it is drawn at icon-size 1. */
  record Image(String address, String format, double height) {}

  private static final String SVG = "image/svg+xml";

  private final Map<String, Image> images = new HashMap<>();

  Sprites(JsonValue style, String path, Consumer<String> notes) {
    if (style.path("metadata").path("jdal:images") instanceof JsonObject own) {
      own.members().forEach((name, entry) -> own(name, entry));
    }
    JsonValue sprite = style.path("sprite");
    if (sprite instanceof JsonArray several) {
      for (JsonValue one : several) {
        String id = one.path("id").asString("default");
        String prefix = id.equals("default") ? "" : id + ":";
        load(one.path("url").asString(null), prefix, path, notes);
      }
    } else {
      load(sprite.asString(null), "", path, notes);
    }
  }

  /** Null if the style has no image of that name. */
  Image get(String name) {
    return images.get(name);
  }

  private void own(String name, JsonValue entry) {
    double height = entry.path("height") instanceof JsonNumber h ? h.doubleValue() : 16;
    String svg = entry.path("svg").asString(null);
    String url = entry.path("url").asString(null);
    if (svg != null) {
      images.put(name, new Image(svgUri(svg), SVG, height));
    } else if (url != null) {
      images.put(name, new Image(url, null, height));
    }
  }

  private static String svgUri(String svg) {
    return "data:"
        + SVG
        + ";base64,"
        + Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));
  }

  private static boolean isWeb(String address) {
    return address.matches("(?i)https?://.*");
  }

  private static final String CURL = "/vsicurl/";

  /**
   * Where the sprite is: a web address, or a path relative to the style. A style may not name other
   * files of the machine.
   */
  private static String locate(String sprite, String style) {
    if (isWeb(sprite)) return CURL + sprite;
    if (style != null && style.startsWith(CURL)) style = style.substring(CURL.length());
    if (style != null && isWeb(style)) return CURL + URI.create(style).resolve(sprite);
    if (style == null
        || sprite.startsWith("/")
        || sprite.contains("..")
        || sprite.contains(":")) {
      return null;
    }
    return VsiPath.sibling(style, sprite);
  }

  private void load(String sprite, String prefix, String style, Consumer<String> notes) {
    if (sprite == null) return;
    int query = sprite.indexOf('?');
    String base = query < 0 ? sprite : sprite.substring(0, query);
    String suffix = query < 0 ? "" : sprite.substring(query);
    String at = locate(base, style);
    if (at == null) {
      notes.accept("the sprite " + sprite + " is not read: not a web address or beside the style");
      return;
    }
    try {
      JsonValue index =
          Json.parse(
              new String(
                  Vsi.global().readAllBytes(at + ".json" + suffix), StandardCharsets.UTF_8));
      byte[] sheet = Vsi.global().readAllBytes(at + ".png" + suffix);
      if (!(index instanceof JsonObject icons) || !isPng(sheet)) {
        notes.accept("the sprite " + sprite + " is not a JSON index and a PNG image");
        return;
      }
      // the width and height are the first values of the header
      ByteBuffer header = ByteBuffer.wrap(sheet, 16, 8);
      int width = header.getInt(), height = header.getInt();
      String data = "data:image/png;base64," + Base64.getEncoder().encodeToString(sheet);
      icons
          .members()
          .forEach((name, icon) -> crop(prefix + name, icon, data, width, height));
    } catch (IOException | RuntimeException e) {
      notes.accept("cannot read the sprite " + sprite + ": " + e.getMessage());
    }
  }

  private static boolean isPng(byte[] data) {
    return data.length > 24
        && data[0] == (byte) 0x89
        && data[1] == 'P'
        && data[2] == 'N'
        && data[3] == 'G';
  }

  private void crop(String name, JsonValue icon, String sheet, int width, int height) {
    if (!(icon.path("x") instanceof JsonNumber x
        && icon.path("y") instanceof JsonNumber y
        && icon.path("width") instanceof JsonNumber w
        && icon.path("height") instanceof JsonNumber h)) {
      return;
    }
    double ratio = icon.path("pixelRatio") instanceof JsonNumber r ? r.doubleValue() : 1;
    String svg =
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\""
            + w.intValue() / ratio
            + "\" height=\""
            + h.intValue() / ratio
            + "\" viewBox=\""
            + x.intValue()
            + " "
            + y.intValue()
            + " "
            + w.intValue()
            + " "
            + h.intValue()
            + "\"><image width=\""
            + width
            + "\" height=\""
            + height
            + "\" href=\""
            + sheet
            + "\"/></svg>";
    images.put(name, new Image(svgUri(svg), SVG, h.intValue() / ratio));
  }
}
