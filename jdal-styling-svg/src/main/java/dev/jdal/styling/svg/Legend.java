package dev.jdal.styling.svg;

import dev.jdal.styling.Converted;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Rule;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Symbolizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The legend of a style sheet as SVG: a sample and a title for each rule, under a heading for each
 * layer if there are several. Text widths are estimated, as there are no font metrics.
 */
public final class Legend {

  private static final double PADDING = 8;
  private static final double GAP = 4;

  private enum Kind {
    POINT,
    LINE,
    AREA,
    TEXT
  }

  /** A heading (no rule), or the sample of a rule. */
  private record Entry(String label, Rule rule, Values values, double width, double height) {}

  private Legend() {}

  public static Converted<String> write(StyleSheet style, LegendOptions options) {
    Set<String> notes = new LinkedHashSet<>();
    Svg measure = new Svg();
    Symbols sizes = new Symbols(measure, options.scaleDenominator(), notes::add);
    List<Entry> entries = new ArrayList<>();
    boolean headings = style.layers().stream().map(LayerStyle::layer).distinct().count() > 1;
    String previous = null;
    for (LayerStyle layer : style.layers()) {
      String heading = layer.title() != null ? layer.title() : layer.layer();
      if (headings && !Objects.equals(previous, layer.layer()) && heading != null) {
        entries.add(new Entry(heading, null, null, 0, options.fontSize() * 1.5));
      }
      previous = layer.layer();
      for (Rule rule : layer.rules()) {
        if (!rule.scales().contains(options.scaleDenominator())) continue;
        if (rule.symbolizers().isEmpty()) continue;
        for (Values.Case c :
            Values.of(rule, style.settings(), options.scaleDenominator(), notes::add)) {
          entries.add(entry(label(layer, rule, c), rule, c.values(), sizes, options));
        }
      }
    }
    return new Converted<>(draw(entries, options, notes), new ArrayList<>(notes));
  }

  private static String label(LayerStyle layer, Rule rule, Values.Case c) {
    String title = rule.title() != null ? rule.title() : rule.name();
    if (title == null && rule.isElse()) title = "other";
    if (c.label() != null) return title == null ? c.label() : title + ": " + c.label();
    if (title != null) return title;
    return layer.title() != null ? layer.title() : Objects.toString(layer.layer(), "");
  }

  private static Entry entry(
      String label, Rule rule, Values v, Symbols sizes, LegendOptions options) {
    double width = options.swatchWidth(), height = options.swatchHeight();
    for (Symbolizer s : rule.symbolizers()) {
      if (s instanceof Symbolizer.Marker m) {
        double size =
            sizes.pixels(Values.reach(m.graphic(), v), m.unit())
                + (m.graphic().source() instanceof dev.jdal.styling.Graphic.Mark mark
                    ? sizes.pixels(Values.width(mark.stroke(), v), m.unit())
                    : 0);
        width = Math.max(width, size + 2);
        height = Math.max(height, size + 2);
      } else if (s instanceof Symbolizer.Line l) {
        height = Math.max(height, sizes.pixels(Values.width(l.stroke(), v), l.unit()) + 4);
      }
    }
    return new Entry(label, rule, v, width, height);
  }

  private static String draw(List<Entry> entries, LegendOptions options, Set<String> notes) {
    double font = options.fontSize();
    double swatch =
        entries.stream().mapToDouble(Entry::width).max().orElse(options.swatchWidth());
    double text = PADDING + swatch + PADDING;
    double width = 2 * PADDING + swatch;
    double height = 2 * PADDING;
    for (Entry e : entries) {
      double at = e.rule() == null ? PADDING : text;
      width = Math.max(width, at + e.label().length() * font * 0.65 + PADDING);
      height += e.height() + GAP;
    }
    Svg svg = new Svg();
    svg.start(
        "svg",
        "xmlns",
        "http://www.w3.org/2000/svg",
        "width",
        Math.ceil(width),
        "height",
        Math.ceil(height),
        "viewBox",
        "0 0 " + Svg.number(Math.ceil(width)) + " " + Svg.number(Math.ceil(height)),
        "font-family",
        "sans-serif",
        "font-size",
        font);
    Symbols symbols = new Symbols(svg, options.scaleDenominator(), notes::add);
    double y = PADDING;
    for (Entry e : entries) {
      double middle = y + e.height() / 2;
      if (e.rule() != null) {
        sample(svg, symbols, e, PADDING, y, swatch);
      }
      svg.start(
          "text",
          "x",
          e.rule() == null ? PADDING : text,
          "y",
          middle,
          "dominant-baseline",
          "central",
          "font-weight",
          e.rule() == null ? "bold" : null);
      svg.text(e.label());
      svg.end();
      y += e.height() + GAP;
    }
    svg.end();
    return svg.toString();
  }

  private static Kind kind(Rule rule) {
    Kind kind = Kind.TEXT;
    for (Symbolizer s : rule.symbolizers()) {
      if (s instanceof Symbolizer.Fill) return Kind.AREA;
      if (s instanceof Symbolizer.Line) kind = Kind.LINE;
      if (s instanceof Symbolizer.Marker && kind == Kind.TEXT) kind = Kind.POINT;
    }
    return kind;
  }

  private static void sample(
      Svg svg, Symbols symbols, Entry e, double x, double y, double width) {
    Kind kind = kind(e.rule());
    Values v = e.values();
    double cx = x + width / 2, cy = y + e.height() / 2;
    Object[] box = {"x", x + 1, "y", y + 1, "width", width - 2, "height", e.height() - 2};
    for (Symbolizer s : e.rule().symbolizers()) {
      switch (s) {
        case Symbolizer.Fill f -> {
          List<Object> paint = new ArrayList<>(symbols.fill(f.fill(), v, f.unit()));
          paint.addAll(symbols.stroke(f.outline(), v, f.unit()));
          svg.empty("rect", Symbols.join(paint, box));
        }
        case Symbolizer.Line l -> {
          List<Object> paint = new ArrayList<>(symbols.stroke(l.stroke(), v, l.unit()));
          paint.add("fill");
          paint.add("none");
          // beside the middle by the offset, positive to the left
          double offset =
              l.offset() == null ? 0 : symbols.pixels(v.number(l.offset(), 0), l.unit());
          if (kind == Kind.AREA) {
            svg.empty("rect", Symbols.join(paint, box));
          } else {
            svg.empty(
                "line",
                Symbols.join(
                    paint, "x1", x, "y1", cy - offset, "x2", x + width, "y2", cy - offset));
          }
        }
        case Symbolizer.Marker m -> symbols.graphic(m.graphic(), v, m.unit(), cx, cy);
        case Symbolizer.Text t -> {
          // beside another symbol a label sample would only hide it
          if (kind == Kind.TEXT) letters(svg, symbols, t, v, cx, cy);
        }
      }
    }
  }

  private static void letters(
      Svg svg, Symbols symbols, Symbolizer.Text t, Values v, double x, double y) {
    Paint halo = t.halo() == null ? null : t.halo().fill();
    svg.start(
        "text",
        "x",
        x,
        "y",
        y,
        "text-anchor",
        "middle",
        "dominant-baseline",
        "central",
        "font-family",
        t.font().families().isEmpty() ? null : String.join(", ", t.font().families()),
        "font-style",
        t.font().style().equals("normal") ? null : t.font().style(),
        "font-weight",
        t.font().weight().equals("normal") ? null : t.font().weight(),
        "fill",
        Values.color(t.fill(), v, "#000000"),
        "stroke",
        halo == null ? null : v.text(halo.color(), "#ffffff"),
        "stroke-width",
        halo == null ? null : 2 * symbols.pixels(v.number(t.halo().radius(), 1), t.unit()),
        "paint-order",
        halo == null ? null : "stroke");
    svg.text("Abc");
    svg.end();
  }
}
