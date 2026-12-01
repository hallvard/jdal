package dev.jdal.server.oapif;

import java.util.Objects;

/**
 * A relation from the features of a collection to those of another, which items give as a property
 * {@code {"title": ..., "href": ...}}. Exactly one of {@code field}, {@code inverseField} and {@code
 * through} says where the data holds it. Features are named by their ids: the id field of a layer if
 * it has one, else the feature id.
 *
 * @param to the collection of the related features
 * @param field a field of this collection that holds the id of the one related feature; the link is
 *     to that feature, and left out when the field is empty
 * @param inverseField a field of {@code to} that holds the id of a feature of this collection; the
 *     link is to the items of {@code to} with that value
 * @param through a table that pairs the ids, for relations between many and many; the link is to the
 *     items of {@code to} with a parameter named after the link back, which {@code to} must therefore
 *     declare through the same table
 * @param title the title of the links, or null for the name of {@code to} (the id for {@code field})
 */
public record LinkDefinition(
    String to, String field, String inverseField, Through through, String title) {

  /**
   * A layer that pairs ids. It is not served as a collection.
   *
   * @param table the layer, which has to be among those of the sources
   * @param from its field with the id of a feature of the collection that declares the link
   * @param to its field with the id of the related feature
   */
  public record Through(String table, String from, String to) {
    public Through {
      Objects.requireNonNull(table, "table");
      Objects.requireNonNull(from, "from");
      Objects.requireNonNull(to, "to");
    }
  }

  public LinkDefinition {
    Objects.requireNonNull(to, "to");
    int ways = (field != null ? 1 : 0) + (inverseField != null ? 1 : 0) + (through != null ? 1 : 0);
    if (ways != 1) {
      throw new IllegalArgumentException("A link needs one of field, inverseField and through");
    }
  }

  public static LinkDefinition field(String to, String field) {
    return new LinkDefinition(to, field, null, null, null);
  }

  public static LinkDefinition inverseField(String to, String inverseField) {
    return new LinkDefinition(to, null, inverseField, null, null);
  }

  public static LinkDefinition through(String to, String table, String from, String toField) {
    return new LinkDefinition(to, null, null, new Through(table, from, toField), null);
  }
}
