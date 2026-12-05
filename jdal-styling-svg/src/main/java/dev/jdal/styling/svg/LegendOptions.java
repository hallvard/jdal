package dev.jdal.styling.svg;

/**
 * @param scaleDenominator show the rules in effect at this scale; NaN for all
 * @param swatchWidth and {@code swatchHeight}: the least size of the sample, in pixels
 */
public record LegendOptions(
    double scaleDenominator, double swatchWidth, double swatchHeight, double fontSize) {

  public static final LegendOptions DEFAULT = new LegendOptions(Double.NaN, 24, 18, 12);

  public LegendOptions atScale(double denominator) {
    return new LegendOptions(denominator, swatchWidth, swatchHeight, fontSize);
  }
}
