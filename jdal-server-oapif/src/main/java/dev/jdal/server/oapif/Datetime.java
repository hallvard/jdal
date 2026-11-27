package dev.jdal.server.oapif;

import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldType;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.function.Predicate;

/**
 * The {@code datetime} parameter: an instant or an interval with {@code ..} for an open end. It
 * applies to the first date or date-time field of a layer; times without zone are taken as UTC.
 * Layers without such a field, and features without a value, always match.
 */
final class Datetime {

  /** A closed time span. */
  private record Span(Instant from, Instant to) {}

  private Datetime() {}

  /** The predicate for {@code value}, or null if it does not restrict {@code type}. */
  static Predicate<Feature> filter(String value, FeatureType type) {
    Span wanted = parse(value);
    for (int i = 0; i < type.fields().size(); i++) {
      FieldType t = type.fields().get(i).type();
      if (t == FieldType.DATE || t == FieldType.DATETIME) {
        int field = i;
        return f -> {
          Span s = span(f.get(field));
          return s == null || (!s.from().isAfter(wanted.to()) && !s.to().isBefore(wanted.from()));
        };
      }
    }
    return null;
  }

  private static Span parse(String value) {
    String[] ends = value.split("/", -1);
    try {
      if (ends.length == 1) return instant(ends[0]);
      if (ends.length == 2 && !(open(ends[0]) && open(ends[1]))) {
        Instant from = open(ends[0]) ? Instant.MIN : instant(ends[0]).from();
        Instant to = open(ends[1]) ? Instant.MAX : instant(ends[1]).to();
        if (!from.isAfter(to)) return new Span(from, to);
      }
    } catch (DateTimeParseException e) {
      // reported below
    }
    throw FeatureServer.ApiException.badParameter("Invalid datetime: " + value);
  }

  private static boolean open(String end) {
    return end.isEmpty() || end.equals("..");
  }

  private static Span instant(String text) {
    if (text.length() == 10) return span(LocalDate.parse(text));
    Instant i = OffsetDateTime.parse(text).toInstant();
    return new Span(i, i);
  }

  private static Span span(Object value) {
    return switch (value) {
      case OffsetDateTime t -> new Span(t.toInstant(), t.toInstant());
      case LocalDateTime t -> {
        Instant i = t.toInstant(ZoneOffset.UTC);
        yield new Span(i, i);
      }
      case LocalDate d ->
          new Span(
              d.atStartOfDay().toInstant(ZoneOffset.UTC),
              d.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).minusNanos(1));
      case null, default -> null;
    };
  }
}
