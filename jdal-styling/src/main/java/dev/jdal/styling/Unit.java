package dev.jdal.styling;

/** The unit of the sizes and widths of a symbolizer. */
public enum Unit {
  /** Pixels as the source format means them. */
  PIXEL,
  MILLIMETRE,
  POINT,
  /** Metres on the ground: the size on screen follows the scale. */
  METRE,
  FOOT;

  /** The size of the OGC standardized rendering pixel, in metres. */
  public static final double OGC_PIXEL = 0.00028;

  /**
   * {@code value} in pixels of 1/96 inch.
   *
   * @param scaleDenominator needed for ground units; NaN gives NaN for them
   */
  public double toPixels(double value, double scaleDenominator) {
    return switch (this) {
      case PIXEL -> value;
      case MILLIMETRE -> value * 96 / 25.4;
      case POINT -> value * 96 / 72;
      case METRE -> value / (scaleDenominator * OGC_PIXEL);
      case FOOT -> value * 0.3048 / (scaleDenominator * OGC_PIXEL);
    };
  }
}
