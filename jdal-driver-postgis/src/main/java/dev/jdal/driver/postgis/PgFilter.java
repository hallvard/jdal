package dev.jdal.driver.postgis;

import dev.jdal.sql.DatabaseFilter;
import dev.jdal.sql.DatabaseFilter.Kind;

/** How attribute filters are preselected in PostgreSQL. */
final class PgFilter implements DatabaseFilter.Dialect {

  private final PgDataset dataset;

  PgFilter(PgDataset dataset) {
    this.dataset = dataset;
  }

  /** Types not listed here are only tested for null: they may compare differently, or not at all. */
  static Kind kind(String udt) {
    return switch (udt) {
      case "int2", "int4", "int8" -> Kind.INTEGER;
      case "float8" -> Kind.REAL;
      case "text", "varchar" -> Kind.TEXT;
      case "uuid" -> Kind.UUID;
      case "date" -> Kind.DATE;
      case "timestamp", "timestamptz" -> Kind.DATETIME;
      default -> Kind.OTHER;
    };
  }

  /** An index on {@code lower(column)} serves this. */
  @Override
  public String fold(String expression) {
    return "lower(" + expression + ")";
  }

  /**
   * ASCII is always safe; accented Latin letters only if the database's locale folds them. Other
   * scripts have letters that lower() and OGR SQL treat differently.
   */
  @Override
  public boolean canFold(String literal) {
    if (literal.chars().allMatch(c -> c < 128)) return true;
    return literal.chars()
            .allMatch(c -> c < 128 || (c >= 0xC0 && c <= 0xFE && c != 0xD7 && c != 0xDF && c != 0xF7))
        && dataset.foldsAccentedLetters();
  }

  @Override
  public String like(String column) {
    return column + " LIKE ? ESCAPE ''";
  }

  @Override
  public String placeholder(Kind kind) {
    return switch (kind) {
      case UUID -> "CAST(? AS uuid)";
      case DATE -> "CAST(? AS date)";
      case DATETIME -> "CAST(? AS timestamp)";
      default -> "?";
    };
  }
}
