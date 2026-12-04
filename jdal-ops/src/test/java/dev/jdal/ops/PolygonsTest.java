package dev.jdal.ops;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.geom.Geometry;
import dev.jdal.geom.Wkt;
import org.junit.jupiter.api.Test;

class PolygonsTest {

  /** A square with a notch in its lower side. */
  private static final Geometry NOTCHED =
      Wkt.read("POLYGON ((0 0, 4 0, 4 3, 6 3, 6 0, 10 0, 10 10, 0 10, 0 0))");

  @Test
  void coversThePolygonWithFewerVertices() {
    for (double simplification : new double[] {0.1, 0.5, 5}) {
      Geometry hull = Polygons.outerHull(NOTCHED, simplification);
      var h = Jts.toJts(hull);
      assertTrue(h.getNumPoints() < 9, hull.toWkt());
      assertTrue(h.covers(Jts.toJts(NOTCHED)), hull.toWkt());
    }
  }

  @Test
  void leavesThePolygonWhereNotAsked() {
    for (double simplification : new double[] {0, 1, 9, 1000}) {
      assertSame(NOTCHED, Polygons.outerHull(NOTCHED, simplification), "" + simplification);
    }
  }

  @Test
  void leavesAnInvalidPolygon() {
    Geometry bowTie = Wkt.read("POLYGON ((0 0, 10 10, 10 5, 10 0, 0 10, 0 5, 0 0))");
    assertSame(bowTie, Polygons.outerHull(bowTie, 0.1));
  }

  @Test
  void unionDissolvesWhatIsShared() {
    Geometry left = Wkt.read("POLYGON ((0 0, 1 0, 1 1, 0 1, 0 0))");
    Geometry right = Wkt.read("POLYGON ((1 0, 2 0, 2 1, 1 1, 1 0))");
    Geometry both = Polygons.union(java.util.List.of(left, right));
    assertEquals(2, Jts.toJts(both).getArea());
    assertEquals(1, Jts.toJts(both).getNumGeometries());
    assertSame(left, Polygons.union(java.util.List.of(left)));
  }
}
