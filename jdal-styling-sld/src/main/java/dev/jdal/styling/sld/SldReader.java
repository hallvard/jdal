package dev.jdal.styling.sld;

import dev.jdal.core.JdalException;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.EvalSettings.FieldRule;
import dev.jdal.expr.EvalSettings.NullRule;
import dev.jdal.expr.EvalSettings.TypeRule;
import dev.jdal.expr.Expression;
import dev.jdal.expr.WhereFilter.Cmp;
import dev.jdal.styling.Converted;
import dev.jdal.styling.Font;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.Halo;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Placement;
import dev.jdal.styling.Rule;
import dev.jdal.styling.ScaleRange;
import dev.jdal.styling.Stroke;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.Unit;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Reads SLD 1.0 and SE 1.1 alike, by local names. Comparisons respect case unless {@code
 * matchCase="false"}; a missing value makes a comparison unknown (to be verified against the
 * servers whose styles we read).
 */
final class SldReader {

  static final EvalSettings SETTINGS =
      new EvalSettings(CaseRule.MATCH, NullRule.UNKNOWN, FieldRule.AS_NULL, TypeRule.NO_MATCH);

  /** What cannot be read, where dropping it would change which features are drawn. */
  private static final class Unreadable extends RuntimeException {
    private static final long serialVersionUID = 1;

    Unreadable(String message) {
      super(message);
    }
  }

  private final String path;
  private final Set<String> notes = new LinkedHashSet<>();
  private String where = "";

  SldReader(String path) {
    this.path = path;
  }

  Converted<StyleSheet> read(byte[] data) {
    Element root = parse(data);
    List<LayerStyle> layers = new ArrayList<>();
    String name = text(root, "Name");
    String title = title(root);
    switch (root.getLocalName()) {
      case "StyledLayerDescriptor" -> {
        for (Element layer : children(root)) {
          switch (layer.getLocalName()) {
            case "NamedLayer", "UserLayer" -> namedLayer(layer, layers);
            case "Name", "Title", "Abstract", "Description" -> {}
            default -> note(layer.getLocalName() + " is not supported");
          }
        }
      }
      case "UserStyle" -> userStyle(root, null, layers);
      case "FeatureTypeStyle" -> featureTypeStyle(root, null, layers);
      default -> throw error("unexpected root element " + root.getLocalName());
    }
    return new Converted<>(
        new StyleSheet(name, title, SETTINGS, layers), new ArrayList<>(notes));
  }

  private JdalException error(String message) {
    return new JdalException((path == null ? "SLD" : path) + ": " + message);
  }

  private Element parse(byte[] data) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      // style files come from others: no document types, so no external entities
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      var builder = factory.newDocumentBuilder();
      builder.setErrorHandler(new DefaultHandler());
      return builder.parse(new ByteArrayInputStream(data)).getDocumentElement();
    } catch (ParserConfigurationException | SAXException | IOException e) {
      throw error("not well formed XML: " + e.getMessage());
    }
  }

  private void note(String message) {
    notes.add(where + message);
  }

  // ------------------------------------------------------------------ DOM helpers

  private static List<Element> children(Element e) {
    List<Element> list = new ArrayList<>();
    for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element c) list.add(c);
    }
    return list;
  }

  private static List<Element> children(Element e, String name) {
    return children(e).stream().filter(c -> c.getLocalName().equals(name)).toList();
  }

  private static Element child(Element e, String name) {
    List<Element> found = children(e, name);
    return found.isEmpty() ? null : found.getFirst();
  }

  private static String text(Element e, String name) {
    Element c = child(e, name);
    if (c == null) return null;
    String t = c.getTextContent().strip();
    return t.isEmpty() ? null : t;
  }

  /** SLD 1.0 has Title, SE 1.1 Description/Title. */
  private static String title(Element e) {
    Element description = child(e, "Description");
    return description != null ? text(description, "Title") : text(e, "Title");
  }

  // ------------------------------------------------------------------ layers and rules

  private void namedLayer(Element layer, List<LayerStyle> layers) {
    String name = text(layer, "Name");
    if (child(layer, "NamedStyle") != null) {
      note("layer " + name + ": styles referred to by name are not available");
    }
    List<Element> styles = children(layer, "UserStyle");
    if (styles.isEmpty()) return;
    Element chosen =
        styles.stream()
            .filter(s -> List.of("1", "true").contains(String.valueOf(text(s, "IsDefault"))))
            .findFirst()
            .orElse(styles.getFirst());
    if (styles.size() > 1) {
      note("layer " + name + ": only one of its " + styles.size() + " styles is read");
    }
    userStyle(chosen, name, layers);
  }

  private void userStyle(Element style, String layer, List<LayerStyle> layers) {
    for (Element e : children(style)) {
      switch (e.getLocalName()) {
        case "FeatureTypeStyle" -> featureTypeStyle(e, layer, layers);
        case "Name", "Title", "Abstract", "Description", "IsDefault" -> {}
        default -> note(e.getLocalName() + " is not supported");
      }
    }
  }

  private void featureTypeStyle(Element fts, String layer, List<LayerStyle> layers) {
    String name = layer != null ? layer : text(fts, "FeatureTypeName");
    List<Rule> rules = new ArrayList<>();
    int number = 0;
    if (child(fts, "Transformation") != null) {
      note("layer " + name + ": rendering transformations are not supported; style dropped");
      return;
    }
    for (Element e : children(fts)) {
      switch (e.getLocalName()) {
        case "Rule" -> {
          number++;
          String ruleName = text(e, "Name") != null ? text(e, "Name") : title(e);
          where =
              (name == null ? "" : "layer " + name + ", ")
                  + "rule "
                  + (ruleName == null ? number : "\"" + ruleName + "\"")
                  + ": ";
          Rule rule = rule(e);
          if (rule != null) rules.add(rule);
          where = "";
        }
        case "Name", "Title", "Abstract", "Description", "FeatureTypeName" -> {}
        case "SemanticTypeIdentifier" -> {}
        case "VendorOption" -> vendorOption(e);
        default -> note(e.getLocalName() + " is not supported");
      }
    }
    layers.add(new LayerStyle(name, title(fts), LayerStyle.Matching.ALL, rules));
  }

  private void vendorOption(Element e) {
    note("vendor option " + e.getAttribute("name") + " is ignored");
  }

  private Rule rule(Element rule) {
    Expression filter = null;
    boolean isElse = false;
    double min = 0, max = Double.POSITIVE_INFINITY;
    List<Symbolizer> symbolizers = new ArrayList<>();
    for (Element e : children(rule)) {
      try {
        switch (e.getLocalName()) {
          case "Filter" -> filter = filter(e);
          case "ElseFilter" -> isElse = true;
          case "MinScaleDenominator" -> min = Double.parseDouble(e.getTextContent().strip());
          case "MaxScaleDenominator" -> max = Double.parseDouble(e.getTextContent().strip());
          case "PointSymbolizer" -> add(symbolizers, point(e));
          case "LineSymbolizer" -> add(symbolizers, line(e));
          case "PolygonSymbolizer" -> add(symbolizers, polygon(e));
          case "TextSymbolizer" -> add(symbolizers, textSymbolizer(e));
          case "Name", "Title", "Abstract", "Description" -> {}
          case "VendorOption" -> vendorOption(e);
          default -> note(e.getLocalName() + " is not supported");
        }
      } catch (Unreadable u) {
        // a rule with half a filter would draw other features: leave it out
        if (e.getLocalName().equals("Filter")) {
          note(u.getMessage() + "; rule dropped");
          return null;
        }
        note(u.getMessage() + "; " + e.getLocalName() + " dropped");
      } catch (NumberFormatException n) {
        throw error(where + "not a number in " + e.getLocalName());
      }
    }
    return new Rule(
        text(rule, "Name"),
        title(rule),
        filter,
        new ScaleRange(min, max),
        isElse,
        symbolizers);
  }

  private static void add(List<Symbolizer> list, Symbolizer s) {
    if (s != null) list.add(s);
  }

  // ------------------------------------------------------------------ filters

  private Expression filter(Element filter) {
    List<Element> parts = children(filter);
    if (parts.size() != 1) throw new Unreadable("filters on feature ids are not supported");
    return predicate(parts.getFirst());
  }

  private Expression predicate(Element e) {
    List<Element> args = children(e);
    CaseRule strings =
        "false".equals(e.getAttribute("matchCase")) ? CaseRule.IGNORE : null;
    switch (e.getLocalName()) {
      case "And" -> {
        return new Expression.And(args.stream().map(this::predicate).toList());
      }
      case "Or" -> {
        return new Expression.Or(args.stream().map(this::predicate).toList());
      }
      case "Not" -> {
        return Expression.not(predicate(argument(e, args, 0)));
      }
      case "PropertyIsEqualTo" -> {
        return compare(Cmp.EQ, e, args, strings);
      }
      case "PropertyIsNotEqualTo" -> {
        return compare(Cmp.NE, e, args, strings);
      }
      case "PropertyIsLessThan" -> {
        return compare(Cmp.LT, e, args, strings);
      }
      case "PropertyIsLessThanOrEqualTo" -> {
        return compare(Cmp.LE, e, args, strings);
      }
      case "PropertyIsGreaterThan" -> {
        return compare(Cmp.GT, e, args, strings);
      }
      case "PropertyIsGreaterThanOrEqualTo" -> {
        return compare(Cmp.GE, e, args, strings);
      }
      case "PropertyIsNull", "PropertyIsNil" -> {
        return new Expression.IsNull(expression(argument(e, args, 0)));
      }
      case "PropertyIsBetween" -> {
        return new Expression.Between(
            expression(argument(e, args, 0)),
            boundary(e, "LowerBoundary"),
            boundary(e, "UpperBoundary"),
            strings);
      }
      case "PropertyIsLike" -> {
        return like(e, args, strings);
      }
      default -> throw new Unreadable("filter " + e.getLocalName() + " is not supported");
    }
  }

  private static Element argument(Element e, List<Element> args, int index) {
    if (index >= args.size()) throw new Unreadable(e.getLocalName() + " lacks an argument");
    return args.get(index);
  }

  private Expression compare(Cmp op, Element e, List<Element> args, CaseRule strings) {
    return new Expression.Compare(
        op,
        expression(argument(e, args, 0)),
        expression(argument(e, args, 1)),
        strings);
  }

  private Expression boundary(Element between, String name) {
    Element boundary = child(between, name);
    if (boundary == null) throw new Unreadable("PropertyIsBetween lacks " + name);
    return value(boundary);
  }

  /** The pattern is rewritten with SQL's wildcards, with a backslash as escape. */
  private Expression like(Element e, List<Element> args, CaseRule strings) {
    String many = e.getAttribute("wildCard");
    String one = e.getAttribute("singleChar");
    String escape =
        e.hasAttribute("escapeChar") ? e.getAttribute("escapeChar") : e.getAttribute("escape");
    String pattern = argument(e, args, 1).getTextContent();
    StringBuilder sql = new StringBuilder();
    for (int i = 0; i < pattern.length(); ) {
      if (!escape.isEmpty() && pattern.startsWith(escape, i)) {
        i += escape.length();
        if (i < pattern.length()) literal(sql, pattern.charAt(i++));
      } else if (!many.isEmpty() && pattern.startsWith(many, i)) {
        sql.append('%');
        i += many.length();
      } else if (!one.isEmpty() && pattern.startsWith(one, i)) {
        sql.append('_');
        i += one.length();
      } else {
        literal(sql, pattern.charAt(i++));
      }
    }
    return new Expression.Like(
        expression(argument(e, args, 0)), sql.toString(), '\\', strings);
  }

  private static void literal(StringBuilder sql, char c) {
    if (c == '%' || c == '_' || c == '\\') sql.append('\\');
    sql.append(c);
  }

  // ------------------------------------------------------------------ expressions

  private Expression expression(Element e) {
    List<Element> args = children(e);
    return switch (e.getLocalName()) {
      case "PropertyName", "ValueReference" -> {
        String name = e.getTextContent().strip();
        if (name.contains("/")) throw new Unreadable("property paths are not supported: " + name);
        yield Expression.property(name.substring(name.indexOf(':') + 1));
      }
      case "Literal" -> Expression.literal(e.getTextContent());
      case "Add" -> arithmetic(Expression.ArithmeticOp.ADD, e, args);
      case "Sub" -> arithmetic(Expression.ArithmeticOp.SUBTRACT, e, args);
      case "Mul" -> arithmetic(Expression.ArithmeticOp.MULTIPLY, e, args);
      case "Div" -> arithmetic(Expression.ArithmeticOp.DIVIDE, e, args);
      case "Recode" -> recode(e);
      case "Categorize" -> categorize(e);
      case "Interpolate" -> interpolate(e);
      case "Function" ->
          throw new Unreadable("function " + e.getAttribute("name") + " is not supported");
      default -> throw new Unreadable("expression " + e.getLocalName() + " is not supported");
    };
  }

  private Expression arithmetic(
      Expression.ArithmeticOp op, Element e, List<Element> args) {
    return new Expression.Arithmetic(
        op,
        number(expression(argument(e, args, 0))),
        number(expression(argument(e, args, 1))));
  }

  /** Text and expressions mixed, as in parameter values and labels. */
  private Expression value(Element e) {
    List<Expression> parts = new ArrayList<>();
    for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element c) {
        parts.add(expression(c));
      } else if ((n.getNodeType() == Node.TEXT_NODE
              || n.getNodeType() == Node.CDATA_SECTION_NODE)
          && !n.getTextContent().isBlank()) {
        parts.add(Expression.literal(n.getTextContent()));
      }
    }
    if (parts.isEmpty()) return Expression.literal("");
    if (parts.size() > 1) return new Expression.Concat(parts);
    Expression only = parts.getFirst();
    return only instanceof Expression.Literal l && l.value() instanceof String s
        ? Expression.literal(s.strip())
        : only;
  }

  /** A literal that reads as a number becomes one. */
  private static Expression number(Expression e) {
    if (e instanceof Expression.Literal l && l.value() instanceof String s) {
      try {
        return Expression.literal(Double.parseDouble(s.strip()));
      } catch (NumberFormatException n) {
        return e;
      }
    }
    return e;
  }

  private Expression part(Element e, String name) {
    Element c = child(e, name);
    if (c == null) throw new Unreadable(e.getLocalName() + " lacks " + name);
    return value(c);
  }

  private static Expression fallback(Element e) {
    return Expression.literal(
        e.hasAttribute("fallbackValue") ? e.getAttribute("fallbackValue") : null);
  }

  private Expression recode(Element e) {
    List<Expression.Branch> branches = new ArrayList<>();
    for (Element item : children(e, "MapItem")) {
      Element data = child(item, "Data");
      if (data == null) throw new Unreadable("MapItem lacks Data");
      branches.add(
          new Expression.Branch(
              List.of(data.getTextContent().strip()), part(item, "Value")));
    }
    return new Expression.Match(part(e, "LookupValue"), branches, fallback(e));
  }

  /** LookupValue, then a Value and pairs of Threshold and Value. */
  private Expression categorize(Element e) {
    List<Element> values = children(e, "Value");
    List<Element> thresholds = children(e, "Threshold");
    if (values.size() != thresholds.size() + 1) {
      throw new Unreadable("Categorize needs one more Value than Thresholds");
    }
    List<Expression.Stop> stops = new ArrayList<>();
    for (int i = 0; i < thresholds.size(); i++) {
      stops.add(
          new Expression.Stop(
              Double.parseDouble(thresholds.get(i).getTextContent().strip()),
              value(values.get(i + 1))));
    }
    return new Expression.Step(part(e, "LookupValue"), value(values.getFirst()), stops);
  }

  private Expression interpolate(Element e) {
    String mode = e.getAttribute("mode");
    if (!mode.isEmpty() && !mode.equals("linear")) {
      note("interpolation mode " + mode + " is read as linear");
    }
    List<Expression.Stop> stops = new ArrayList<>();
    for (Element point : children(e, "InterpolationPoint")) {
      Element data = child(point, "Data");
      if (data == null) throw new Unreadable("InterpolationPoint lacks Data");
      stops.add(
          new Expression.Stop(
              Double.parseDouble(data.getTextContent().strip()), part(point, "Value")));
    }
    return new Expression.Interpolate(part(e, "LookupValue"), 1, stops);
  }

  // ------------------------------------------------------------------ symbolizers

  private Unit unit(Element symbolizer) {
    String uom = symbolizer.getAttribute("uom");
    if (uom.isEmpty() || uom.endsWith("/pixel")) return Unit.PIXEL;
    if (uom.endsWith("/metre") || uom.endsWith("/meter")) return Unit.METRE;
    if (uom.endsWith("/foot")) return Unit.FOOT;
    note("unknown unit " + uom + " is read as pixel");
    return Unit.PIXEL;
  }

  /** Notes the children of {@code e} that are not among those read. */
  private void others(Element e, String... read) {
    for (Element c : children(e)) {
      String name = c.getLocalName();
      if (List.of(read).contains(name)
          || List.of("Name", "Title", "Abstract", "Description").contains(name)) continue;
      if (name.equals("VendorOption")) vendorOption(c);
      else note(name + " in " + e.getLocalName() + " is not supported");
    }
  }

  private Map<String, Expression> parameters(Element e) {
    Map<String, Expression> map = new LinkedHashMap<>();
    for (Element c : children(e)) {
      if (c.getLocalName().equals("CssParameter") || c.getLocalName().equals("SvgParameter")) {
        map.putIfAbsent(c.getAttribute("name"), value(c));
      }
    }
    return map;
  }

  private void unknownParameters(Map<String, Expression> parameters, String... read) {
    for (String name : parameters.keySet()) {
      if (!List.of(read).contains(name)) note("parameter " + name + " is not supported");
    }
  }

  private Symbolizer point(Element e) {
    others(e, "Geometry", "Graphic");
    geometry(e);
    Element graphic = child(e, "Graphic");
    Graphic g =
        graphic == null
            ? Graphic.of(defaultMark("square"), 6)
            : graphic(graphic);
    return new Symbolizer.Marker(g, unit(e));
  }

  private void geometry(Element symbolizer) {
    Element geometry = child(symbolizer, "Geometry");
    if (geometry != null) {
      note(
          "the geometry given as "
              + geometry.getTextContent().strip()
              + " is ignored: the feature's own is drawn");
    }
  }

  private Symbolizer line(Element e) {
    others(e, "Geometry", "Stroke", "PerpendicularOffset");
    geometry(e);
    Element stroke = child(e, "Stroke");
    if (stroke == null) return null;
    Element offset = child(e, "PerpendicularOffset");
    return new Symbolizer.Line(
        stroke(stroke), offset == null ? null : number(value(offset)), unit(e));
  }

  private Symbolizer polygon(Element e) {
    others(e, "Geometry", "Fill", "Stroke");
    geometry(e);
    Element fill = child(e, "Fill");
    Element stroke = child(e, "Stroke");
    return new Symbolizer.Fill(
        fill == null ? null : paint(fill, "#808080"),
        stroke == null ? null : stroke(stroke),
        unit(e));
  }

  private Paint paint(Element fill, String color) {
    others(fill, "CssParameter", "SvgParameter", "GraphicFill");
    Map<String, Expression> p = parameters(fill);
    unknownParameters(p, "fill", "fill-opacity");
    return new Paint(
        p.getOrDefault("fill", Expression.literal(color)),
        number(p.getOrDefault("fill-opacity", Expression.literal(1.0))),
        pattern(fill, "GraphicFill"));
  }

  private Graphic pattern(Element parent, String name) {
    Element holder = child(parent, name);
    if (holder == null) return null;
    Element graphic = child(holder, "Graphic");
    return graphic == null ? null : graphic(graphic);
  }

  private Stroke stroke(Element stroke) {
    others(stroke, "CssParameter", "SvgParameter", "GraphicStroke", "GraphicFill");
    Map<String, Expression> p = parameters(stroke);
    unknownParameters(
        p,
        "stroke",
        "stroke-opacity",
        "stroke-width",
        "stroke-dasharray",
        "stroke-dashoffset",
        "stroke-linecap",
        "stroke-linejoin");
    Graphic pattern = pattern(stroke, "GraphicStroke");
    if (pattern == null) pattern = pattern(stroke, "GraphicFill");
    String join = constant(p, "stroke-linejoin");
    return new Stroke(
        p.getOrDefault("stroke", Expression.literal("#000000")),
        number(p.getOrDefault("stroke-opacity", Expression.literal(1.0))),
        number(p.getOrDefault("stroke-width", Expression.literal(1.0))),
        dashes(constant(p, "stroke-dasharray")),
        numberOf(constant(p, "stroke-dashoffset"), 0),
        constant(p, "stroke-linecap"),
        "mitre".equals(join) ? "miter" : join,
        pattern);
  }

  /** The parameter where it must be the same for all features. */
  private String constant(Map<String, Expression> parameters, String name) {
    Expression e = parameters.get(name);
    if (e == null) return null;
    if (e instanceof Expression.Literal l) return String.valueOf(l.value());
    note("parameter " + name + " cannot depend on the feature; ignored");
    return null;
  }

  private double numberOf(String text, double fallback) {
    if (text == null) return fallback;
    try {
      return Double.parseDouble(text.strip());
    } catch (NumberFormatException e) {
      note("not a number: " + text);
      return fallback;
    }
  }

  private List<Double> dashes(String text) {
    if (text == null) return List.of();
    List<Double> list = new ArrayList<>();
    for (String s : text.strip().split("[\\s,]+")) list.add(numberOf(s, 0));
    return list;
  }

  private static Graphic.Mark defaultMark(String shape) {
    return new Graphic.Mark(shape, Paint.of("#808080"), Stroke.of("#000000", 1));
  }

  private Graphic graphic(Element graphic) {
    others(
        graphic, "Mark", "ExternalGraphic", "Size", "Rotation", "Opacity", "Displacement");
    Graphic.Source source = null;
    for (Element e : children(graphic)) {
      Graphic.Source found =
          switch (e.getLocalName()) {
            case "Mark" -> mark(e);
            case "ExternalGraphic" -> external(e);
            default -> null;
          };
      if (found == null) continue;
      if (source == null) source = found;
      else note("only the first of the symbols of a Graphic is used");
    }
    if (source == null) source = defaultMark("square");
    Element size = child(graphic, "Size");
    Element rotation = child(graphic, "Rotation");
    Element opacity = child(graphic, "Opacity");
    Element displacement = child(graphic, "Displacement");
    return new Graphic(
        source,
        size == null
            ? source instanceof Graphic.Mark ? Expression.literal(6.0) : null
            : number(value(size)),
        rotation == null ? Expression.literal(0.0) : number(value(rotation)),
        opacity == null ? Expression.literal(1.0) : number(value(opacity)),
        displacement == null ? 0 : numberOf(text(displacement, "DisplacementX"), 0),
        displacement == null ? 0 : numberOf(text(displacement, "DisplacementY"), 0));
  }

  private Graphic.Source mark(Element mark) {
    others(mark, "WellKnownName", "Fill", "Stroke");
    String shape = text(mark, "WellKnownName");
    if (shape == null) shape = "square";
    Element fill = child(mark, "Fill");
    Element stroke = child(mark, "Stroke");
    if (fill == null && stroke == null) return defaultMark(shape);
    return new Graphic.Mark(
        shape,
        fill == null ? null : paint(fill, "#808080"),
        stroke == null ? null : stroke(stroke));
  }

  private Graphic.Source external(Element e) {
    Element resource = child(e, "OnlineResource");
    if (resource == null) {
      note("embedded graphics are not supported");
      return null;
    }
    String href = resource.getAttributeNS("http://www.w3.org/1999/xlink", "href");
    return new Graphic.External(resolve(href), text(e, "Format"));
  }

  /** A relative reference is relative to the style file. */
  private String resolve(String href) {
    if (href.startsWith("file:")) href = href.substring(5);
    if (path == null || href.startsWith("/") || href.matches("[A-Za-z][A-Za-z0-9+.-]*:.*")) {
      return href;
    }
    return path.substring(0, path.lastIndexOf('/') + 1) + href;
  }

  private Symbolizer textSymbolizer(Element e) {
    others(e, "Geometry", "Label", "Font", "LabelPlacement", "Halo", "Fill");
    geometry(e);
    Element label = child(e, "Label");
    if (label == null) {
      note("TextSymbolizer without Label");
      return null;
    }
    Element font = child(e, "Font");
    Map<String, Expression> p = font == null ? Map.of() : parameters(font);
    unknownParameters(p, "font-family", "font-style", "font-weight", "font-size");
    List<String> families = new ArrayList<>();
    if (font != null) {
      for (Element c : children(font)) {
        if (c.getAttribute("name").equals("font-family")) {
          families.add(c.getTextContent().strip());
        }
      }
    }
    String style = constant(p, "font-style");
    String weight = constant(p, "font-weight");
    Element halo = child(e, "Halo");
    Element fill = child(e, "Fill");
    Halo around = null;
    if (halo != null) {
      Element radius = child(halo, "Radius");
      Element haloFill = child(halo, "Fill");
      around =
          new Halo(
              haloFill == null ? Paint.of("#ffffff") : paint(haloFill, "#ffffff"),
              radius == null ? Expression.literal(1.0) : number(value(radius)));
    }
    return new Symbolizer.Text(
        value(label),
        new Font(
            families,
            style == null ? "normal" : style,
            weight == null ? "normal" : weight,
            number(p.getOrDefault("font-size", Expression.literal(10.0)))),
        fill == null ? Paint.of("#000000") : paint(fill, "#808080"),
        around,
        placement(child(e, "LabelPlacement")),
        unit(e));
  }

  private Placement placement(Element placement) {
    Element line = placement == null ? null : child(placement, "LinePlacement");
    if (line != null) {
      others(line, "PerpendicularOffset");
      return new Placement.AlongLine(numberOf(text(line, "PerpendicularOffset"), 0));
    }
    Element point = placement == null ? null : child(placement, "PointPlacement");
    if (point == null) return new Placement.AtPoint(0, 0.5, 0, 0, 0);
    others(point, "AnchorPoint", "Displacement", "Rotation");
    Element anchor = child(point, "AnchorPoint");
    Element displacement = child(point, "Displacement");
    return new Placement.AtPoint(
        anchor == null ? 0 : numberOf(text(anchor, "AnchorPointX"), 0),
        anchor == null ? 0.5 : numberOf(text(anchor, "AnchorPointY"), 0.5),
        displacement == null ? 0 : numberOf(text(displacement, "DisplacementX"), 0),
        displacement == null ? 0 : numberOf(text(displacement, "DisplacementY"), 0),
        numberOf(text(point, "Rotation"), 0));
  }
}
