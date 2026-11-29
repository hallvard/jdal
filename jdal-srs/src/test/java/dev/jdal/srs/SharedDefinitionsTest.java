package dev.jdal.srs;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Coordinate system definitions are loaded once and used by all threads. */
class SharedDefinitionsTest {

  /** Different projections and datums, each with a point inside its area. */
  private static final List<int[]> CASES =
      List.of(
          new int[] {25833, 15, 65},
          new int[] {3857, 10, 60},
          new int[] {3035, 10, 52},
          new int[] {27700, -2, 53},
          new int[] {23032, 9, 61},
          new int[] {3995, 10, 80},
          new int[] {2154, 2, 47},
          new int[] {31370, 4, 51});

  private static double[] there(int epsg, double lon, double lat) {
    var srs = SpatialReference.fromEpsg(epsg);
    double[] c = {lon, lat, 0};
    CoordinateTransformation.between(SpatialReference.WGS84, srs).transform(c);
    CoordinateTransformation.between(srs, SpatialReference.fromEpsg(4258)).transform(c);
    return c;
  }

  @Test
  void threadsGetWhatOneThreadGets() {
    var expected =
        IntStream.range(0, 800)
            .mapToObj(i -> CASES.get(i % CASES.size()))
            .map(c -> there(c[0], c[1] + 0.001, c[2]))
            .toList();
    var got =
        IntStream.range(0, 800)
            .parallel()
            .mapToObj(i -> CASES.get(i % CASES.size()))
            .map(c -> there(c[0], c[1] + 0.001, c[2]))
            .toList();
    for (int i = 0; i < expected.size(); i++) {
      assertTrue(Arrays.equals(expected.get(i), got.get(i)), "case " + CASES.get(i % 8)[0]);
    }
  }
}
