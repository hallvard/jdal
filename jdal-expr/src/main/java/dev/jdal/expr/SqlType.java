package dev.jdal.expr;

/** Types of the SQL engine's expressions (GDAL's {@code swq_field_type}). */
public enum SqlType {
  INTEGER,
  INTEGER64,
  FLOAT,
  STRING,
  BOOLEAN,
  DATE,
  TIME,
  TIMESTAMP,
  GEOMETRY,
  OTHER,
  ERROR;

  public boolean isInteger() {
    return this == INTEGER || this == INTEGER64;
  }

  public boolean isDateLike() {
    return this == DATE || this == TIME || this == TIMESTAMP;
  }

  public String displayName() {
    return switch (this) {
      case INTEGER -> "integer";
      case INTEGER64 -> "bigint";
      case FLOAT -> "float";
      case STRING -> "string";
      case BOOLEAN -> "boolean";
      case DATE -> "date";
      case TIME -> "time";
      case TIMESTAMP -> "timestamp";
      case GEOMETRY -> "geometry";
      default -> "unknown";
    };
  }
}
