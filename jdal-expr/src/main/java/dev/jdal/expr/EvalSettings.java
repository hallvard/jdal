package dev.jdal.expr;

/**
 * How an {@link Expression} treats the cases where query and styling languages differ.
 * {@link #OGR_SQL} is the behaviour of attribute filters.
 *
 * @param strings whether string comparisons respect case
 * @param nulls what a comparison with a missing value gives
 * @param missingField what a property the feature type does not have means
 * @param mismatch what a comparison of unlike types (a string field with a number) means
 */
public record EvalSettings(
    CaseRule strings, NullRule nulls, FieldRule missingField, TypeRule mismatch) {

  /** Case of strings in comparisons. */
  public enum CaseRule {
    /** As OGR SQL: ignored, except by LIKE. */
    OGR_SQL,
    IGNORE,
    MATCH
  }

  /** Comparisons with missing values. */
  public enum NullRule {
    /** The result is unknown, as in SQL: neither the comparison nor its negation holds. */
    UNKNOWN,
    /** Null is a value of its own: equal to null only, and unequal to everything else. */
    VALUE
  }

  /** Properties that are not in the feature type. */
  public enum FieldRule {
    ERROR,
    AS_NULL
  }

  /** Comparisons of unlike types. */
  public enum TypeRule {
    ERROR,
    /** The result is unknown: neither the comparison nor its negation holds. */
    NO_MATCH,
    /** The string is read as a number; unknown if it is none. */
    CONVERT
  }

  /** As attribute filters evaluate. */
  public static final EvalSettings OGR_SQL =
      new EvalSettings(CaseRule.OGR_SQL, NullRule.UNKNOWN, FieldRule.ERROR, TypeRule.ERROR);

  public EvalSettings withStrings(CaseRule value) {
    return new EvalSettings(value, nulls, missingField, mismatch);
  }

  public EvalSettings withNulls(NullRule value) {
    return new EvalSettings(strings, value, missingField, mismatch);
  }

  public EvalSettings withMissingField(FieldRule value) {
    return new EvalSettings(strings, nulls, value, mismatch);
  }

  public EvalSettings withMismatch(TypeRule value) {
    return new EvalSettings(strings, nulls, missingField, value);
  }
}
