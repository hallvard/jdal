package dev.jdal.geoforge;

import java.util.List;

/**
 * What a GeoForge model says about a service over a relational database, in terms that do not
 * depend on how the service is configured: the collections, where their properties and links are
 * stored, and the words that describe them. A {@link JdalConfig} turns it into the configuration of
 * jdal's server; other servers can have a writer of their own.
 *
 * @param collections by id
 * @param pairTables tables that only pair the ids of two collections, which are not collections
 * @param notes what the model asks for that the binding leaves out, and why
 */
public record ServiceModel(
    List<Collection> collections, List<String> pairTables, List<String> notes) {

  /** What a collection holds. */
  public enum CollectionKind {
    /** Features of a type. */
    FEATURE,
    /** The values of a datatype that a feature has many of, one row each. */
    DATA
  }

  /**
   * @param id the name of the collection, which is that of its table
   * @param title the name of the type in the model
   * @param description what the model says the type is, or null
   * @param table the table
   * @param geometryColumn the column of the geometry the collection is known by, or null
   * @param severalGeometries whether the table has other geometry columns
   * @param properties as items give them
   * @param links to other collections
   */
  public record Collection(
      String id,
      String title,
      String description,
      CollectionKind kind,
      String table,
      String geometryColumn,
      boolean severalGeometries,
      List<Property> properties,
      List<Link> links) {}

  /**
   * A value of a feature, or an object made up of values.
   *
   * @param name as items give it
   * @param description what the model says it is, or null
   * @param column the column of a value; null for an object
   * @param type the type of a value ({@code Integer}, {@code Real}, ...), or null for text
   * @param datatype the name of the datatype of an object, or null for a value
   * @param members what an object is made up of
   */
  public record Property(
      String name,
      String description,
      String column,
      String type,
      String datatype,
      List<Property> members) {

    public boolean isObject() {
      return datatype != null;
    }
  }

  /** How a link finds the features it leads to. */
  public enum LinkKind {
    /** A column here holds the id of the feature linked to. */
    FIELD,
    /** A column there holds the id of this feature. */
    INVERSE_FIELD,
    /** A table pairs the ids of the two. */
    THROUGH
  }

  /**
   * @param name as items give it
   * @param description what the model says the relation is, or null
   * @param to the id of the collection linked to
   * @param column the column of {@link LinkKind#FIELD} and {@link LinkKind#INVERSE_FIELD}
   * @param table the table of {@link LinkKind#THROUGH}
   * @param from the column of that table that holds the id of this feature
   * @param toColumn the column of that table that holds the id of the feature linked to
   */
  public record Link(
      String name,
      String description,
      String to,
      LinkKind kind,
      String column,
      String table,
      String from,
      String toColumn) {}
}
