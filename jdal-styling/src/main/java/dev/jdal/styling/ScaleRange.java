package dev.jdal.styling;

/** Scale denominators from {@code min} (included) to {@code max} (excluded). */
public record ScaleRange(double min, double max) {

  public static final ScaleRange ALL = new ScaleRange(0, Double.POSITIVE_INFINITY);

  /** An unknown (NaN) scale is within every range. */
  public boolean contains(double denominator) {
    return Double.isNaN(denominator) || (denominator >= min && denominator < max);
  }
}
