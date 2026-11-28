package dev.jdal.feature;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * An embedded object: a property of a feature type made up of some of its fields. The values stay
 * flat, one per field; the object is information in the schema, for formats that can nest.
 *
 * @param name the name of the property, or of the member in an enclosing object
 * @param datatype the name of the declared datatype, or null
 * @param parts the members, in order
 */
public record ObjectDefn(String name, String datatype, List<ObjectPart> parts)
    implements ObjectPart {

  /**
   * @param name the name of the member
   * @param field the name of the field that holds its value
   */
  public record Member(String name, String field) implements ObjectPart {}

  public ObjectDefn {
    Objects.requireNonNull(name, "name");
    parts = List.copyOf(parts);
  }

  /** The names of the fields that make up this object, including those of nested objects. */
  public Stream<String> fieldNames() {
    return parts.stream()
        .flatMap(
            p ->
                switch (p) {
                  case Member m -> Stream.of(m.field());
                  case ObjectDefn o -> o.fieldNames();
                });
  }
}
