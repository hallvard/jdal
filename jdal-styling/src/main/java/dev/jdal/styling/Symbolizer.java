package dev.jdal.styling;

import dev.jdal.expr.Expression;

/** One way of drawing a feature. Usable without a rule, as in legends. */
public sealed interface Symbolizer {

  /** The unit of its sizes and widths. */
  Unit unit();

  /** A symbol at a point. */
  record Marker(Graphic graphic, Unit unit) implements Symbolizer {}

  /**
   * @param offset sideways from the line, positive to the left; null for none
   */
  record Line(Stroke stroke, Expression offset, Unit unit) implements Symbolizer {}

  /** A polygon; {@code fill} or {@code outline} may be null. */
  record Fill(Paint fill, Stroke outline, Unit unit) implements Symbolizer {}

  record Text(
      Expression label, Font font, Paint fill, Halo halo, Placement placement, Unit unit)
      implements Symbolizer {}
}
