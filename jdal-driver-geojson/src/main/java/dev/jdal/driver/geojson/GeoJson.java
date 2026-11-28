package dev.jdal.driver.geojson;

import dev.jdal.feature.Feature;
import dev.jdal.geom.Geometry;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonValue;

/** GeoJSON encoding of single features, for code that builds its own documents. */
public final class GeoJson {

  private GeoJson() {}

  /**
   * The {@code Feature} object of {@code f}: id (the fid, if it has one), properties and the first
   * geometry. Coordinates are written as they are, without reprojection.
   *
   * @throws IllegalArgumentException if a coordinate is not finite
   */
  public static JsonObject feature(Feature f) {
    return GeoJsonWriter.toJson(f);
  }

  /**
   * The geometry that a GeoJSON geometry object describes.
   *
   * @throws IllegalArgumentException if it is not one
   */
  public static Geometry geometry(JsonValue value) {
    return GeoJsonGeometry.read(value);
  }
}
