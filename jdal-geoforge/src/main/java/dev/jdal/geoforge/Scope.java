package dev.jdal.geoforge;

import dev.jdal.core.JdalException;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.geoforge.GeoForgeModel.Kind;
import dev.jdal.geoforge.GeoForgeModel.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Which types of a model the service is made from. There are two sets: the <em>root types</em> are
 * the feature types that become collections; the <em>types</em> are everything the translation may
 * use (the types of objects, the targets of links, data tables). A type is in a set if it matches
 * one of the patterns of {@code include} (all, if there are none) and none of {@code exclude}.
 * A root type must also be in the types.
 *
 * <p>A pattern is matched against the qualified name, such as {@code no.ngu.nadag.Borehull}:
 * {@code *} stands for any characters but a dot, {@code **} for any characters at all, and the
 * rest is literal. So {@code no.ngu.nadag.**} is the package and its packages,
 * {@code no.ngu.nadag.*} only the package, and {@code **.Sample} a type of that name anywhere.
 * Builtin types are always in the types.
 *
 * <p>In the template: {@code "include": {"root-types": [..], "types": [..]}} and the same for
 * {@code "exclude"}; a single pattern may be a string.
 */
record Scope(
    List<Pattern> includeRoots,
    List<Pattern> includeTypes,
    List<Pattern> excludeRoots,
    List<Pattern> excludeTypes) {

  static final Scope ALL = new Scope(List.of(), List.of(), List.of(), List.of());

  /** Whether the types may be used. */
  boolean allows(Type type) {
    return type.kind() == Kind.BUILTIN
        || (matchesAny(includeTypes, true, type) && !matchesAny(excludeTypes, false, type));
  }

  /** Whether a feature type is a root type; the type's tags are not looked at here. */
  boolean isRoot(Type type) {
    return allows(type)
        && matchesAny(includeRoots, true, type)
        && !matchesAny(excludeRoots, false, type);
  }

  private static boolean matchesAny(List<Pattern> patterns, boolean ifNone, Type type) {
    if (patterns.isEmpty()) return ifNone;
    return patterns.stream().anyMatch(p -> p.matcher(type.qname()).matches());
  }

  static Scope read(JsonObject template) {
    JsonValue include = template.path("include");
    JsonValue exclude = template.path("exclude");
    var inc = section("include", include);
    var exc = section("exclude", exclude);
    return new Scope(inc.get("root-types"), inc.get("types"), exc.get("root-types"), exc.get("types"));
  }

  private static Map<String, List<Pattern>> section(String name, JsonValue value) {
    var out = new java.util.HashMap<String, List<Pattern>>();
    out.put("root-types", List.of());
    out.put("types", List.of());
    if (value == null || value instanceof dev.jdal.json.JsonNull) return out;
    if (!(value instanceof JsonObject o)) {
      throw new JdalException(
          name + " must be an object with root-types and types, each a pattern or a list of them");
    }
    o.members()
        .forEach(
            (key, v) -> {
              if (!out.containsKey(key)) {
                throw new JdalException(
                    name + " has the unknown member '" + key + "'; use root-types or types");
              }
              out.put(key, patterns(name + "." + key, v));
            });
    return out;
  }

  private static List<Pattern> patterns(String where, JsonValue v) {
    var out = new ArrayList<Pattern>();
    if (v instanceof JsonString s) out.add(glob(s.value()));
    else if (v instanceof JsonArray a) {
      for (JsonValue e : a) {
        if (e instanceof JsonString s) out.add(glob(s.value()));
        else throw new JdalException(where + " must hold patterns, which are text");
      }
    } else throw new JdalException(where + " must be a pattern or a list of patterns");
    return List.copyOf(out);
  }

  /** The pattern as a regular expression. */
  static Pattern glob(String glob) {
    var sb = new StringBuilder();
    for (int i = 0; i < glob.length(); i++) {
      char c = glob.charAt(i);
      if (c == '*') {
        if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
          sb.append(".*");
          i++;
        } else sb.append("[^.]*");
      } else sb.append(Pattern.quote(String.valueOf(c)));
    }
    return Pattern.compile(sb.toString());
  }
}
