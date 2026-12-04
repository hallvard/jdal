package dev.jdal.ops;

import dev.jdal.geom.Geometry;
import dev.jdal.geom.Wkb;
import java.util.List;
import org.locationtech.jts.geom.util.GeometryFixer;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import org.locationtech.jts.simplify.PolygonHullSimplifier;

/** Operations on polygons that make new ones. */
public final class Polygons {

  private Polygons() {}

  /**
   * What is in any of the polygons or multipolygons, as one of them. A single one is returned as it
   * is; of several, those that are not valid are repaired first.
   */
  public static Geometry union(List<Geometry> polygonal) {
    if (polygonal.size() == 1) return polygonal.getFirst();
    var parts =
        polygonal.stream()
            .map(Jts::toJts)
            .map(g -> g.isValid() ? g : GeometryFixer.fix(g))
            .toList();
    return from(UnaryUnionOp.union(parts));
  }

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
  public static Geometry outerHull(Geometry polygonal, double simplification) {
    if (!(simplification > 0) || simplification == 1) return polygonal;
    var original = Jts.toJts(polygonal);
    int vertices = original.getNumPoints();
    double fraction = simplification < 1 ? simplification : simplification / vertices;
    if (fraction >= 1 || !original.isValid()) return polygonal;
    var hull = PolygonHullSimplifier.hull(original, true, fraction);
    if (hull.getNumPoints() >= vertices) return polygonal;
    return from(hull);
  }

  private static Geometry from(org.locationtech.jts.geom.Geometry g) {
    return Wkb.read(new WKBWriter().write(g));
  }
}
