package dev.jdal.styling.svg;

import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.Expression;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.Unit;
import java.util.function.Consumer;

/** Single symbols as SVG images, for maps drawn by others (such as MapLibre). */
public final class SymbolImages {

  /** An SVG document and its size in pixels. */
  public record Image(String svg, double width, double height) {}

  private SymbolImages() {}

  /**
   * A mark, centred in an image with room for its outline. Values that depend on the feature are
   * drawn with their defaults and noted.
   *
   * @param size in pixels
   * @param unit of the widths in the mark
   */
  public static Image mark(
      Graphic.Mark mark,
      double size,
      Unit unit,
      EvalSettings settings,
      Consumer<String> notes) {
    Values values = Values.constant(settings, notes);
    double outline = unit.toPixels(Values.width(mark.stroke(), values), Double.NaN);
    if (Double.isNaN(outline)) outline = Values.width(mark.stroke(), values);
    // the miter at the tips of a star reaches more than one and a half widths beyond the shape
    double side = Math.ceil(size + 4 * outline + 2);
    Graphic graphic = Graphic.of(mark, size);
    Svg svg = open(side);
    new Symbols(svg, Double.NaN, notes)
        .graphic(sized(graphic, size, unit), values, unit, side / 2, side / 2);
    svg.end();
    return new Image(svg.toString(), side, side);
  }

  /** The tile of a graphic repeated over an area; its side is the size of the graphic. */
  public static Image tile(
      Graphic graphic, Unit unit, EvalSettings settings, Consumer<String> notes) {
    Values values = Values.constant(settings, notes);
    Svg svg;
    double side = unit.toPixels(values.number(graphic.size(), 8), Double.NaN);
    if (Double.isNaN(side)) {
      notes.accept("sizes in ground units are shown as pixels in a pattern");
      side = values.number(graphic.size(), 8);
      unit = Unit.PIXEL;
    }
    svg = open(side);
    Symbols symbols = new Symbols(svg, Double.NaN, notes);
    symbols.tiled(graphic, values, unit, side);
    svg.end();
    return new Image(svg.toString(), side, side);
  }

  /** The graphic with a size that comes to {@code pixels} in its unit. */
  private static Graphic sized(Graphic graphic, double pixels, Unit unit) {
    double one = unit.toPixels(1, Double.NaN);
    return new Graphic(
        graphic.source(),
        Expression.literal(Double.isNaN(one) ? pixels : pixels / one),
        graphic.rotation(),
        graphic.opacity(),
        0,
        0);
  }

  private static Svg open(double side) {
    Svg svg = new Svg();
    svg.start(
        "svg",
        "xmlns",
        "http://www.w3.org/2000/svg",
        "width",
        side,
        "height",
        side,
        "viewBox",
        "0 0 " + Svg.number(side) + " " + Svg.number(side));
    return svg;
  }

  /**
   * The address of an external image: a data URI for a file named as an image, otherwise the
   * reference itself.
   */
  public static String address(Graphic.External image, Consumer<String> notes) {
    return Symbols.address(image, notes);
  }
}
