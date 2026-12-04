package dev.jdal.ops;

import dev.jdal.geom.Geometry;
import dev.jdal.geom.Wkb;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.simplify.PolygonHullSimplifier;

/** Polygons with fewer vertices that cover the ones they are made from. */
public final class Hulls {

  private Hulls() {}

  /**
   * An outer hull of a polygon or multipolygon: it has some of its vertices and covers all of it, so
   * a test for what intersects the hull misses nothing that intersects the polygon.
   *
   * @param polygonal the polygon or multipolygon
   * @param simplification below 1, the fraction of the vertices to keep; above 1, the number of
   *     vertices to aim at; 0 or 1 for no simplification
   * @return the hull, or the argument itself where nothing is to be gained, or where it is not a
   *     valid polygon, since no hull of such is sure to cover it
   */
  public static Geometry outer(Geometry polygonal, double simplification) {
    if (!(simplification > 0) || simplification == 1) return polygonal;
    var original = Jts.toJts(polygonal);
    int vertices = original.getNumPoints();
    double fraction = simplification < 1 ? simplification : simplification / vertices;
    if (fraction >= 1 || !original.isValid()) return polygonal;
    var hull = PolygonHullSimplifier.hull(original, true, fraction);
    if (hull.getNumPoints() >= vertices) return polygonal;
    return Wkb.read(new WKBWriter().write(hull));
  }
}
