package dev.jdal.styling.maplibre;

import java.util.Locale;
import java.util.Map;

/** CSS colours, as MapLibre styles write them. */
final class Colors {

  private Colors() {}

  /** An opaque colour as {@code #rrggbb}, and how opaque it was. */
  record Color(String hex, double alpha) {}

  private static final Map<String, Integer> NAMED =
      Map.ofEntries(
          Map.entry("black", 0x000000),
          Map.entry("silver", 0xc0c0c0),
          Map.entry("gray", 0x808080),
          Map.entry("grey", 0x808080),
          Map.entry("white", 0xffffff),
          Map.entry("maroon", 0x800000),
          Map.entry("red", 0xff0000),
          Map.entry("purple", 0x800080),
          Map.entry("fuchsia", 0xff00ff),
          Map.entry("magenta", 0xff00ff),
          Map.entry("green", 0x008000),
          Map.entry("lime", 0x00ff00),
          Map.entry("olive", 0x808000),
          Map.entry("yellow", 0xffff00),
          Map.entry("navy", 0x000080),
          Map.entry("blue", 0x0000ff),
          Map.entry("teal", 0x008080),
          Map.entry("aqua", 0x00ffff),
          Map.entry("cyan", 0x00ffff),
          Map.entry("orange", 0xffa500),
          Map.entry("brown", 0xa52a2a),
          Map.entry("pink", 0xffc0cb),
          Map.entry("darkgray", 0xa9a9a9),
          Map.entry("darkgrey", 0xa9a9a9),
          Map.entry("lightgray", 0xd3d3d3),
          Map.entry("lightgrey", 0xd3d3d3),
          Map.entry("darkred", 0x8b0000),
          Map.entry("darkgreen", 0x006400),
          Map.entry("darkblue", 0x00008b),
          Map.entry("lightblue", 0xadd8e6),
          Map.entry("lightgreen", 0x90ee90));

  /** Null if {@code text} is no colour this knows. */
  static Color parse(String text) {
    String s = text.strip().toLowerCase(Locale.ROOT);
    if (s.equals("transparent")) return new Color("#000000", 0);
    Integer named = NAMED.get(s);
    if (named != null) return new Color(hex(named), 1);
    try {
      if (s.startsWith("#")) return hexadecimal(s.substring(1));
      int open = s.indexOf('(');
      if (open < 0 || !s.endsWith(")")) return null;
      String function = s.substring(0, open);
      String[] p = s.substring(open + 1, s.length() - 1).strip().split("[\\s,/]+");
      if (p.length != 3 && p.length != 4) return null;
      double alpha = p.length == 4 ? Math.clamp(part(p[3], 1), 0, 1) : 1;
      return switch (function) {
        case "rgb", "rgba" ->
            new Color(hex(rgb(part(p[0], 255), part(p[1], 255), part(p[2], 255))), alpha);
        case "hsl", "hsla" ->
            new Color(
                hex(hsl(Double.parseDouble(p[0]), part(p[1], 1), part(p[2], 1))), alpha);
        default -> null;
      };
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static Color hexadecimal(String digits) {
    if (!digits.matches("[0-9a-f]{3,4}|[0-9a-f]{6}|[0-9a-f]{8}")) return null;
    if (digits.length() < 6) {
      StringBuilder twice = new StringBuilder();
      for (char c : digits.toCharArray()) twice.append(c).append(c);
      digits = twice.toString();
    }
    double alpha =
        digits.length() == 8 ? Integer.parseInt(digits.substring(6), 16) / 255.0 : 1;
    return new Color("#" + digits.substring(0, 6), alpha);
  }

  /** A number, or a percentage of {@code whole}. */
  private static double part(String text, double whole) {
    return text.endsWith("%")
        ? Double.parseDouble(text.substring(0, text.length() - 1)) * whole / 100
        : Double.parseDouble(text);
  }

  private static int rgb(double r, double g, double b) {
    return channel(r) << 16 | channel(g) << 8 | channel(b);
  }

  private static int channel(double value) {
    return (int) Math.round(Math.clamp(value, 0, 255));
  }

  private static int hsl(double hue, double saturation, double lightness) {
    double a = saturation * Math.min(lightness, 1 - lightness);
    double[] channels = new double[3];
    int[] offsets = {0, 8, 4};
    for (int i = 0; i < 3; i++) {
      double k = (offsets[i] + ((hue % 360 + 360) % 360) / 30) % 12;
      channels[i] = 255 * (lightness - a * Math.max(-1, Math.min(Math.min(k - 3, 9 - k), 1)));
    }
    return rgb(channels[0], channels[1], channels[2]);
  }

  private static String hex(int rgb) {
    return String.format("#%06x", rgb);
  }
}
