package dev.jdal.styling;

import dev.jdal.expr.Expression;
import java.util.List;

/**
 * @param color {@code #rrggbb}
 * @param dashes lengths of dashes and gaps; empty for a solid line
 * @param cap {@code butt}, {@code round} or {@code square}; null for the default
 * @param join {@code miter}, {@code round} or {@code bevel}; null for the default
 * @param pattern a graphic repeated along the line instead of the colour, or null
 */
public record Stroke(
    Expression color,
    Expression opacity,
    Expression width,
    List<Double> dashes,
    double dashOffset,
    String cap,
    String join,
    Graphic pattern) {

  public Stroke {
    dashes = List.copyOf(dashes);
  }

  public static Stroke of(String color, double width) {
    return new Stroke(
        Expression.literal(color),
        Expression.literal(1.0),
        Expression.literal(width),
        List.of(),
        0,
        null,
        null,
        null);
  }
}
