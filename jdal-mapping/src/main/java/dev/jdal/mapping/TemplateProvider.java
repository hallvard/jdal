package dev.jdal.mapping;

import dev.jdal.core.JdalException;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.ServiceLoader;

/**
 * Makes a text from other fields of the feature: {@code &#123;name&#125;} is the value of field
 * {@code name}, and {@code &#123;name:lower:url&#125;} has the {@link TemplateModifier}s applied in
 * order. Doubled braces stand for a brace. The value is missing if any field it reads is.
 */
public final class TemplateProvider implements ValueProvider {

  @Override
  public String key() {
    return "template";
  }

  /** A piece of the template: text, or a field with modifiers. */
  private record Part(String text, int field, List<TemplateModifier> modifiers) {}

  @Override
  public Provided create(String argument, FeatureType source) {
    var parts = new ArrayList<Part>();
    var reads = new ArrayList<String>();
    var text = new StringBuilder();
    int i = 0;
    while (i < argument.length()) {
      char c = argument.charAt(i);
      if ((c == '{' || c == '}') && i + 1 < argument.length() && argument.charAt(i + 1) == c) {
        text.append(c);
        i += 2;
      } else if (c == '}') {
        throw bad(argument, "a } with no { before it");
      } else if (c == '{') {
        int end = argument.indexOf('}', i);
        if (end < 0) throw bad(argument, "a { with no } after it");
        if (!text.isEmpty()) parts.add(new Part(text.toString(), -1, List.of()));
        text.setLength(0);
        String[] spec = argument.substring(i + 1, end).split(":", -1);
        int field = source.fieldIndex(spec[0]).orElse(-1);
        if (field < 0) {
          throw bad(argument, "no field '" + spec[0] + "' in layer '" + source.name() + "'");
        }
        var modifiers = new ArrayList<TemplateModifier>();
        for (int k = 1; k < spec.length; k++) modifiers.add(modifier(argument, spec[k]));
        reads.add(source.fields().get(field).name());
        parts.add(new Part(null, field, List.copyOf(modifiers)));
        i = end + 1;
      } else {
        text.append(c);
        i++;
      }
    }
    if (!text.isEmpty()) parts.add(new Part(text.toString(), -1, List.of()));
    if (reads.isEmpty()) throw bad(argument, "it reads no field");
    var names = List.copyOf(reads);
    var all = List.copyOf(parts);
    // a template of one field and nothing else turns that field's value into another, one to one
    boolean one = all.size() == 1 && all.get(0).text() == null;
    return new Provided() {
      @Override
      public List<String> reads() {
        return names;
      }

      @Override
      public Optional<String> converts() {
        return one ? Optional.of(names.get(0)) : Optional.empty();
      }

      @Override
      public Optional<Set<String>> stored(String value) {
        if (!one) return Optional.empty();
        Set<String> values = Set.of(value);
        var modifiers = all.get(0).modifiers();
        for (int k = modifiers.size() - 1; k >= 0; k--) {
          var next = new java.util.LinkedHashSet<String>();
          for (String v : values) {
            Optional<Set<String>> before = modifiers.get(k).invert(v);
            if (before.isEmpty()) return Optional.empty();
            next.addAll(before.get());
          }
          values = next;
        }
        return Optional.of(values);
      }

      @Override
      public Object value(Feature f) {
        var out = new StringBuilder();
        for (Part part : all) {
          if (part.text() != null) {
            out.append(part.text());
            continue;
          }
          Object value = f.get(part.field());
          if (value == null) return null;
          String s = String.valueOf(value);
          for (TemplateModifier m : part.modifiers()) s = m.apply(s);
          out.append(s);
        }
        return out.toString();
      }
    };
  }

  private static TemplateModifier modifier(String template, String name) {
    for (TemplateModifier m : ServiceLoader.load(TemplateModifier.class)) {
      if (m.name().equals(name)) return m;
    }
    throw bad(template, "no modifier '" + name + "'");
  }

  private static JdalException bad(String template, String problem) {
    return Mapping.error("template '" + template + "': " + problem);
  }
}
