package dev.jdal.styling;

/** Where a label goes. */
public sealed interface Placement {

  /**
   * At a point.
   *
   * @param anchorX the part of the label at the point, 0 left to 1 right
   * @param anchorY 0 bottom to 1 top
   * @param displacementY upwards
   * @param rotation degrees clockwise
   */
  record AtPoint(
      double anchorX,
      double anchorY,
      double displacementX,
      double displacementY,
      double rotation)
      implements Placement {}

  /** Along a line, {@code offset} to its left. */
  record AlongLine(double offset) implements Placement {}
}
