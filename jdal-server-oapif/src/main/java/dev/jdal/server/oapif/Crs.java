package dev.jdal.server.oapif;

import dev.jdal.srs.SpatialReference;

/**
 * A CRS as the API names it. {@code swap} says that coordinates are written northing (latitude)
 * first, as EPSG URIs require for such CRS.
 */
record Crs(String uri, SpatialReference srs, boolean swap) {

  static final Crs CRS84 =
      new Crs("http://www.opengis.net/def/crs/OGC/1.3/CRS84", SpatialReference.WGS84, false);

  static Crs epsg(SpatialReference srs) {
    return new Crs(
        "http://www.opengis.net/def/crs/EPSG/0/" + srs.epsg(),
        SpatialReference.fromEpsg(srs.epsg()),
        srs.northingFirst());
  }
}
