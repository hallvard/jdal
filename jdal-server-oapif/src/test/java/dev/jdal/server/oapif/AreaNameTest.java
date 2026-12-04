package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A download restricted to areas that are named. */
class AreaNameTest {

  @TempDir Path dir;

  private static final String AREAS =
      """
      "areas": {
        "kommune": {"location": "grenser.gpkg", "layer": "kommune",
                    "id": "nummer", "names": ["navn", "annet"]},
        "fylke": {"location": "grenser.gpkg", "layer": "fylke",
                  "id": "nummer", "names": ["navn"]}
      }
      """;

  /**
   * Points at longitude 5..14, latitude 60. Kommuner as boxes: Aust 0301 around 5..6, Vest 5001
   * around 7..8, twice Sambo (1515 around 9, 1818 around 10), and 4000 in two parts around 12 and
   * 14. Fylke 50, in UTM 33, around 11..13, with more vertices than a given area may have.
   */
  @BeforeEach
  void data() {
    try (Dataset ds = Jdal.create("GPKG", dir.resolve("points.gpkg").toString(), Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "points",
                  GeometryType.POINT,
                  SpatialReference.WGS84,
                  List.of(FieldDefn.of("x", FieldType.INTEGER))),
              Map.of());
      for (int x = 5; x < 15; x++) {
        l.insert(Feature.builder(l.type()).set("x", x).geometry(Point.xy(x, 60)).build());
      }
    }
    try (Dataset ds = Jdal.create("GPKG", dir.resolve("grenser.gpkg").toString(), Map.of())) {
      Layer k =
          ds.createLayer(
              FeatureType.of(
                  "kommune",
                  GeometryType.POLYGON,
                  SpatialReference.WGS84,
                  List.of(
                      FieldDefn.of("nummer", FieldType.STRING),
                      FieldDefn.of("navn", FieldType.STRING),
                      FieldDefn.of("annet", FieldType.STRING))),
              Map.of());
      area(k, "0301", "Aust", null, box(4.5, 6.5));
      area(k, "5001", "Vest", "Máze", box(6.5, 8.5));
      area(k, "1515", "Sambo", null, box(8.5, 9.5));
      area(k, "1818", "Sambo", null, box(9.5, 10.5));
      area(k, "4000", "Delt", null, box(11.5, 12.5));
      area(k, "4000", "Delt", null, box(13.5, 14.5));
      SpatialReference utm = SpatialReference.fromEpsg(25833);
      Layer f =
          ds.createLayer(
              FeatureType.of(
                  "fylke",
                  GeometryType.POLYGON,
                  utm,
                  List.of(
                      FieldDefn.of("nummer", FieldType.INTEGER),
                      FieldDefn.of("navn", FieldType.STRING))),
              Map.of());
      try {
        // a box from 10.5 to 13.5 with many points along its sides
        var xy = new ArrayList<Double>();
        int steps = 3000;
        double[][] corners = {{10.5, 59.5}, {13.5, 59.5}, {13.5, 60.5}, {10.5, 60.5}, {10.5, 59.5}};
        for (int c = 0; c < 4; c++) {
          for (int i = 0; i < steps; i++) {
            for (int d = 0; d < 2; d++) {
              xy.add(corners[c][d] + (corners[c + 1][d] - corners[c][d]) * i / steps);
            }
          }
        }
        xy.add(10.5);
        xy.add(59.5);
        Geometry big =
            Polygon.of(
                CoordinateSequence.xy(xy.stream().mapToDouble(Double::doubleValue).toArray()));
        f.insert(
            Feature.builder(f.type())
                .set("nummer", 50)
                .set("navn", "Midt")
                .geometry(
                    CoordinateTransformation.between(SpatialReference.WGS84, utm).transform(big))
                .build());
      } catch (dev.jdal.srs.TransformException e) {
        throw new AssertionError(e);
      }
    }
  }

  private static Geometry box(double west, double east) {
    return Polygon.of(
        CoordinateSequence.xy(west, 59.5, east, 59.5, east, 60.5, west, 60.5, west, 59.5));
  }

  private static void area(Layer l, String number, String name, String other, Geometry g) {
    l.insert(
        Feature.builder(l.type())
            .set("nummer", number)
            .set("navn", name)
            .set("annet", other)
            .geometry(g)
            .build());
  }

  private FeatureApi api(String areas) throws IOException {
    Path config =
        Files.writeString(
            dir.resolve("api.json"),
            "{\"sources\": [{\"location\": \"points.gpkg\"}]"
                + (areas.isEmpty() ? "" : ", " + areas)
                + "}");
    return ApiConfig.read(config.toString()).open();
  }

  /** The values of x in the downloaded file. */
  private List<Object> x(ApiResponse r) throws IOException {
    try (r) {
      Path file = Files.createTempFile(dir, "got", ".gpkg");
      try (var out = Files.newOutputStream(file)) {
        r.writeTo(out);
      }
      assertEquals(200, r.status(), Files.readString(file, StandardCharsets.ISO_8859_1));
      try (Dataset ds = Jdal.open(file.toString());
          Stream<Feature> s = ds.layers().getFirst().features()) {
        return s.map(f -> f.get("x")).sorted().toList();
      }
    }
  }

  private static ApiResponse get(FeatureApi api, String query) {
    return api.handle(new ApiRequest("GET", "/download", query, "http://localhost", null));
  }

  private static ApiResponse post(FeatureApi api, String body) {
    InputStream in = new java.io.ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    return api.handle(new ApiRequest("POST", "/download", null, "http://localhost", in));
  }

  private static List<Object> values(Integer... v) {
    return List.of((Object[]) v);
  }

  @Test
  void byNumberOrName() throws IOException {
    try (FeatureApi api = api(AREAS)) {
      assertEquals(values(7, 8), x(get(api, "area-name=kommune:5001")));
      assertEquals(values(7, 8), x(get(api, "area-name=kommune:vest")));
      assertEquals(values(7, 8), x(get(api, "area-name=kommune:M%C3%81ZE")));
      assertEquals(values(5, 6), x(get(api, "area-name=kommune:0301")));
      assertEquals(values(9), x(get(api, "area-name=kommune:1515")));
      // two parts with one number
      assertEquals(values(12, 14), x(get(api, "area-name=kommune:Delt")));
      // an area in another CRS, with a number field and very many vertices
      assertEquals(values(11, 12, 13), x(get(api, "area-name=fylke:50")));
      assertEquals(values(11, 12, 13), x(get(api, "area-name=fylke:Midt")));
    }
  }

  @Test
  void severalAreas() throws IOException {
    try (FeatureApi api = api(AREAS)) {
      assertEquals(values(5, 6, 7, 8), x(get(api, "area-name=kommune:Aust,kommune:Vest")));
      assertEquals(
          IntStream.of(7, 8, 11, 12, 13).boxed().map(i -> (Object) i).toList(),
          x(post(api, "{\"area-name\": [\"kommune:5001\", \"fylke:Midt\"]}")));
      assertEquals(values(7, 8), x(post(api, "{\"area-name\": \"kommune:Vest\"}")));
    }
  }

  @Test
  void refusals() throws IOException {
    try (FeatureApi api = api(AREAS)) {
      Map.of(
              "area-name=kommune:Sambo", "give one of 1515, 1818",
              "area-name=kommune:Nord", "There is no kommune Nord",
              "area-name=bydel:1", "there are kommune, fylke",
              "area-name=Vest", "type:name",
              "area-name=kommune:Vest&bbox=1,2,3,4", "only one of")
          .forEach((query, message) -> refused(get(api, query), message));
      refused(post(api, "{\"area-name\": []}"), "type:name");
    }
    try (FeatureApi api = api("")) {
      refused(get(api, "area-name=kommune:Vest"), "no named areas");
    }
  }

  private static void refused(ApiResponse r, String message) {
    try (r) {
      var out = new java.io.ByteArrayOutputStream();
      r.writeTo(out);
      assertEquals(400, r.status(), out.toString(StandardCharsets.UTF_8));
      assertTrue(out.toString(StandardCharsets.UTF_8).contains(message), out.toString());
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  @Test
  void theDefinitionIsCheckedAtTheStart() {
    Map.of(
            "\"layer\": \"kommune\", \"id\": \"nr\"", "has no field nr",
            "\"id\": \"nummer\"", "name the layer",
            "\"layer\": \"bydel\", \"id\": \"nummer\"", "bydel",
            "\"layer\": \"kommune\"", "id")
        .forEach(
            (members, message) -> {
              var e =
                  assertThrows(
                      JdalException.class,
                      () ->
                          api(
                              "\"areas\": {\"k\": {\"location\": \"grenser.gpkg\", "
                                  + members
                                  + "}}"));
              assertTrue(e.getMessage().contains(message), members + ": " + e.getMessage());
            });
  }

  @Test
  void theDefinitionOfTheApiTellsOfThem() throws IOException {
    try (FeatureApi api = api(AREAS);
        ApiResponse r = api.handle(new ApiRequest("GET", "/api", null, "http://localhost", null))) {
      var out = new java.io.ByteArrayOutputStream();
      r.writeTo(out);
      assertTrue(out.toString(StandardCharsets.UTF_8).contains("area-name"));
    }
  }
}
