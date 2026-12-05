package dev.jdal.styling;

import dev.jdal.core.JdalException;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.Expression;
import dev.jdal.expr.ExpressionEvaluator;
import dev.jdal.feature.FeatureType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Lists everything in a layer style that does not fit a feature type. */
public final class StyleCheck {

  private StyleCheck() {}

  public static List<String> check(LayerStyle style, FeatureType type, EvalSettings settings) {
    Set<String> found = new LinkedHashSet<>();
    int number = 0;
    for (Rule rule : style.rules()) {
      number++;
      String where =
          "rule " + (rule.name() != null ? "\"" + rule.name() + "\"" : number) + ": ";
      for (Expression e : expressions(rule)) {
        try {
          ExpressionEvaluator.compile(e, type, settings, m -> found.add(where + m));
        } catch (JdalException error) {
          found.add(where + error.getMessage());
        }
      }
    }
    return new ArrayList<>(found);
  }

  /** The filter of the rule and the values of its symbolizers. */
  public static List<Expression> expressions(Rule rule) {
    List<Expression> all = new ArrayList<>();
    add(all, rule.filter());
    for (Symbolizer s : rule.symbolizers()) {
      switch (s) {
        case Symbolizer.Marker m -> graphic(all, m.graphic());
        case Symbolizer.Line l -> {
          stroke(all, l.stroke());
          add(all, l.offset());
        }
        case Symbolizer.Fill f -> {
          paint(all, f.fill());
          stroke(all, f.outline());
        }
        case Symbolizer.Text t -> {
          add(all, t.label());
          if (t.font() != null) add(all, t.font().size());
          paint(all, t.fill());
          if (t.halo() != null) {
            paint(all, t.halo().fill());
            add(all, t.halo().radius());
          }
        }
      }
    }
    return all;
  }

  private static void add(List<Expression> all, Expression e) {
    if (e != null) all.add(e);
  }

  private static void paint(List<Expression> all, Paint p) {
    if (p == null) return;
    add(all, p.color());
    add(all, p.opacity());
    graphic(all, p.pattern());
  }

  private static void stroke(List<Expression> all, Stroke s) {
    if (s == null) return;
    add(all, s.color());
    add(all, s.opacity());
    add(all, s.width());
    graphic(all, s.pattern());
  }

  private static void graphic(List<Expression> all, Graphic g) {
    if (g == null) return;
    add(all, g.size());
    add(all, g.rotation());
    add(all, g.opacity());
    if (g.source() instanceof Graphic.Mark m) {
      paint(all, m.fill());
      stroke(all, m.stroke());
    }
  }
}
