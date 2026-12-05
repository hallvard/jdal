package dev.jdal.styling;

import dev.jdal.expr.Expression;

/**
 * A point symbol.
 *
 * @param rotation degrees clockwise
 * @param displacementX to the right
 * @param displacementY upwards
 */
public record Graphic(
    Source source,
    Expression size,
    Expression rotation,
    Expression opacity,
    double displacementX,
    double displacementY) {

  public sealed interface Source {}

  /**
   * A named shape: {@code square}, {@code circle}, {@code triangle}, {@code star}, {@code cross},
   * {@code x}, or a name of the source format. {@code fill} and {@code stroke} may be null.
   */
  public record Mark(String shape, Paint fill, Stroke stroke) implements Source {}

  /** An image; {@code href} is a URL or a path, {@code format} a media type or null. */
  public record External(String href, String format) implements Source {}

  public static Graphic of(Source source, double size) {
    return new Graphic(
        source,
        Expression.literal(size),
        Expression.literal(0.0),
        Expression.literal(1.0),
        0,
        0);
  }
}
