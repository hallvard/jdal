package dev.jdal.expr;

/** What an expression can ask about the drawing it is evaluated for; NaN where unknown. */
public record EvalContext(double scaleDenominator, double zoom) {

  public static final EvalContext NONE = new EvalContext(Double.NaN, Double.NaN);

  public static EvalContext atScale(double scaleDenominator) {
    return new EvalContext(scaleDenominator, Double.NaN);
  }
}
