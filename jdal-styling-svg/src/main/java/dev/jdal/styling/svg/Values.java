package dev.jdal.styling.svg;

import dev.jdal.expr.EvalContext;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.FieldRule;
import dev.jdal.expr.EvalSettings.TypeRule;
import dev.jdal.expr.Expression;
import dev.jdal.expr.ExpressionEvaluator;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Rule;
import dev.jdal.styling.StyleCheck;
import dev.jdal.styling.Stroke;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The values of a rule's expressions for a feature. In a legend that is a made up one with at most
 * one property, the one the entries of a data driven rule differ in.
 */
final class Values {

  /** One entry of a rule: what it adds to the label, and the values of its sample. */
  record Case(String label, Values values) {}

  private final EvalSettings settings;
  private final Feature feature;
  private final EvalContext context;
  private final Consumer<String> notes;
  private final String property;
  /** Of the features of a map; null in a legend. */
  private final Map<Expression, ExpressionEvaluator> compiled;

  private Values(
      EvalSettings settings,
      String property,
      Object value,
      double scale,
      Consumer<String> notes) {
    this.settings =
        settings.withMissingField(FieldRule.AS_NULL).withMismatch(TypeRule.CONVERT);
    this.context = EvalContext.atScale(scale);
    this.notes = notes;
    this.property = property;
    this.compiled = null;
    List<FieldDefn> fields = new ArrayList<>();
    if (property != null) {
      fields.add(
          FieldDefn.of(
              property, value instanceof Number ? FieldType.REAL : FieldType.STRING));
    }
    var builder = Feature.builder(FeatureType.of("legend", fields));
    if (property != null && value != null) {
      builder.set(property, value instanceof Number n ? n.doubleValue() : value.toString());
    }
    this.feature = builder.build();
  }

  private Values(
      EvalSettings settings,
      Feature feature,
      EvalContext context,
      Consumer<String> notes,
      Map<Expression, ExpressionEvaluator> compiled) {
    this.settings = settings;
    this.feature = feature;
    this.context = context;
    this.notes = notes;
    this.property = null;
    this.compiled = compiled;
  }

  /** For the features of a map; ask it for the values {@link #of(Feature)} each. */
  static Values drawing(EvalSettings settings, EvalContext context, Consumer<String> notes) {
    return new Values(settings, null, context, notes, new IdentityHashMap<>());
  }

  Values of(Feature f) {
    return new Values(settings, f, context, notes, compiled);
  }

  /** For a symbol of no particular feature. */
  static Values constant(EvalSettings settings, Consumer<String> notes) {
    return new Values(settings, null, null, Double.NaN, notes);
  }

  Object get(Expression e, Object fallback) {
    if (e == null) return fallback;
    if (e instanceof Expression.Literal l) return l.value() == null ? fallback : l.value();
    if (compiled != null) {
      Object value =
          compiled
              .computeIfAbsent(
                  e, x -> ExpressionEvaluator.compile(x, feature.type(), settings, notes))
              .value(feature, context);
      return value == null ? fallback : value;
    }
    Set<String> unknown = new LinkedHashSet<>(e.properties());
    unknown.remove(property);
    if (!unknown.isEmpty() && !(e instanceof Expression.Concat)) {
      notes.accept("a value depending on " + unknown + " is shown with its default");
    }
    if (usesZoom(e)) notes.accept("a value depending on the zoom level is shown with its default");
    Object value =
        ExpressionEvaluator.compile(e, feature.type(), settings).value(feature, context);
    return value == null ? fallback : value;
  }

  private static boolean usesZoom(Expression e) {
    return e == Expression.Variable.ZOOM || e.children().stream().anyMatch(Values::usesZoom);
  }

  double number(Expression e, double fallback) {
    Object value = get(e, fallback);
    if (value instanceof Number n) return n.doubleValue();
    try {
      return Double.parseDouble(value.toString().strip());
    } catch (NumberFormatException x) {
      notes.accept("not a number: " + value);
      return fallback;
    }
  }

  String text(Expression e, String fallback) {
    return get(e, fallback).toString();
  }

  /** The entries of a rule: one, unless a match, step or interpolation on a property drives it. */
  static List<Case> of(
      Rule rule, EvalSettings settings, double scale, Consumer<String> notes) {
    Expression driver = null;
    for (Expression e : StyleCheck.expressions(rule)) {
      if (e != rule.filter() && driver == null) driver = find(e);
    }
    List<Case> cases = new ArrayList<>();
    switch (driver) {
      case null -> cases.add(new Case(null, new Values(settings, null, null, scale, notes)));
      case Expression.Match m -> {
        String name = ((Expression.Property) m.input()).name();
        for (Expression.Branch b : m.branches()) {
          String label =
              String.join(", ", b.labels().stream().map(String::valueOf).toList());
          cases.add(
              new Case(
                  label, new Values(settings, name, b.labels().getFirst(), scale, notes)));
        }
        cases.add(new Case("other", new Values(settings, name, null, scale, notes)));
      }
      case Expression.Step s -> {
        String name = ((Expression.Property) s.input()).name();
        var stops = s.stops();
        double first = stops.isEmpty() ? 0 : stops.getFirst().at();
        cases.add(
            new Case(
                "< " + Svg.number(first),
                new Values(settings, name, first - 1, scale, notes)));
        for (int i = 0; i < stops.size(); i++) {
          double at = stops.get(i).at();
          String label =
              i + 1 < stops.size()
                  ? Svg.number(at) + " – " + Svg.number(stops.get(i + 1).at())
                  : "≥ " + Svg.number(at);
          cases.add(new Case(label, new Values(settings, name, at, scale, notes)));
        }
      }
      case Expression.Interpolate i -> {
        String name = ((Expression.Property) i.input()).name();
        for (Expression.Stop stop : i.stops()) {
          cases.add(
              new Case(
                  Svg.number(stop.at()),
                  new Values(settings, name, stop.at(), scale, notes)));
        }
      }
      default -> throw new IllegalStateException(driver.toString());
    }
    return cases;
  }

  private static Expression find(Expression e) {
    boolean drives =
        e instanceof Expression.Match m && m.input() instanceof Expression.Property
            || e instanceof Expression.Step s && s.input() instanceof Expression.Property
            || e instanceof Expression.Interpolate i
                && i.input() instanceof Expression.Property;
    if (drives) return e;
    for (Expression child : e.children()) {
      Expression found = find(child);
      if (found != null) return found;
    }
    return null;
  }

  /** The widest a stroke or a graphic reaches, to make room for it. */
  static double reach(Graphic g, Values v) {
    return g == null ? 0 : v.number(g.size(), 16);
  }

  static double width(Stroke s, Values v) {
    return s == null ? 0 : v.number(s.width(), 1);
  }

  static String color(Paint p, Values v, String fallback) {
    return p == null ? "none" : v.text(p.color(), fallback);
  }
}
