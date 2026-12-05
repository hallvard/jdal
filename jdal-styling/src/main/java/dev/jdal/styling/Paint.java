package dev.jdal.styling;

import dev.jdal.expr.Expression;

/**
 * What an area is filled with: a colour, or a graphic repeated over it.
 *
 * @param color {@code #rrggbb}
 * @param opacity 0 to 1
 * @param pattern null for a plain colour
 */
public record Paint(Expression color, Expression opacity, Graphic pattern) {

  public static Paint of(String color) {
    return new Paint(Expression.literal(color), Expression.literal(1.0), null);
  }
}
