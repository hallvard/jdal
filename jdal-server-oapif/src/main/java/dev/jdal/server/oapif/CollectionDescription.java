package dev.jdal.server.oapif;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The words that describe a collection and its properties to people: what the collection list, the
 * schema and the queryables say. All of them are optional; a collection without a title is called
 * by its id, and a property by its name.
 *
 * @param title title of the collection, or null
 * @param description what the collection holds, or null
 * @param properties by the name of the property as items give it, which is the name of a field or
 *     of an embedded object
 */
public record CollectionDescription(
    String title, String description, Map<String, Property> properties) {

  /**
   * @param title title of the property, or null
   * @param description what the property holds, or null
   */
  public record Property(String title, String description) {}

  public CollectionDescription {
    properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
  }

  static final CollectionDescription NONE = new CollectionDescription(null, null, Map.of());

  Property property(String name) {
    return properties.get(name);
  }
}
