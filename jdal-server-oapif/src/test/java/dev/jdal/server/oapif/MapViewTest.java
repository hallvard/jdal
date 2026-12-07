package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Point;
import dev.jdal.geom.Wkt;
import dev.jdal.srs.SpatialReference;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Features drawn as SVG, legends and the HTML map view. */
class MapViewTest {

  @TempDir Path dir;

  private static final String SLD =
      """
      <StyledLayerDescriptor version="1.0.0" xmlns="http://www.opengis.net/sld"
          xmlns:ogc="http://www.opengis.net/ogc">
        <NamedLayer><Name>stations</Name><UserStyle><FeatureTypeStyle>
          <Rule><Title>High</Title>
            <ogc:Filter><ogc:PropertyIsGreaterThan>
              <ogc:PropertyName>height</ogc:PropertyName><ogc:Literal>100</ogc:Literal>
            </ogc:PropertyIsGreaterThan></ogc:Filter>
            <PointSymbolizer><Graphic><Mark><WellKnownName>star</WellKnownName>
              <Fill><CssParameter name="fill">#ff0000</CssParameter></Fill>
            </Mark><Size>12</Size></Graphic></PointSymbolizer>
          </Rule>
        </FeatureTypeStyle></UserStyle></NamedLayer>
      </StyledLayerDescriptor>
      """;

  @BeforeEach
  void data() throws IOException {
    try (Dataset ds = Jdal.create("GPKG", dir.resolve("stations.gpkg").toString(), Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "stations",
                  GeometryType.POINT,
                  SpatialReference.WGS84,
                  List.of(
                      FieldDefn.of("name", FieldType.STRING),
                      FieldDefn.of("height", FieldType.REAL))),
              Map.of());
      insert(l, "Oslo", 23, 10.75, 59.91);
      insert(l, "Finse", 1222, 7.50, 60.60);
      insert(l, "Tromsø", 100.5, 18.95, 69.65);
    }
    Files.writeString(dir.resolve("height.sld"), SLD);
  }

  private static void insert(Layer l, String name, double height, double x, double y) {
    l.insert(
        Feature.builder(l.type())
            .set("name", name)
            .set("height", height)
            .geometry(Point.xy(x, y))
            .build());
  }

  private FeatureApi api(String members) throws IOException {
    Path file = dir.resolve("api.json");
    Files.writeString(file, "{\"sources\": [{\"location\": \"stations.gpkg\"}]" + members + "}");
    return ApiConfig.read(file.toString()).open();
  }

  private static final String STYLED =
      ", \"collections\": {\"stations\": {\"title\": \"Weather <stations>\","
          + " \"styles\": {\"height\": \"height.sld\"}}}";

  private record Answer(int status, String type, String body) {}

  private static Answer get(FeatureApi api, String path, String query) throws IOException {
    try (ApiResponse r =
        api.handle(ApiRequest.get(path, query, "http://localhost/api"))) {
      var out = new ByteArrayOutputStream();
      r.writeTo(out);
      assertEquals(out.size(), r.length());
      return new Answer(
          r.status(), r.headers().get("Content-Type"), out.toString(StandardCharsets.UTF_8));
    }
  }

  private static int count(String text, String part) {
    return text.split(Pattern.quote(part), -1).length - 1;
  }

  private static final String ITEMS = "/collections/stations/items";

  @Test
  void drawsWhatTheStyleTakesInTheBox() throws IOException {
    try (FeatureApi api = api(STYLED)) {
      Answer all = get(api, ITEMS, "f=svg&bbox=5,58,20,70&width=300");
      assertEquals(200, all.status(), all.body());
      assertEquals("image/svg+xml;charset=utf-8", all.type());
      assertTrue(all.body().startsWith("<svg "), all.body());
      assertTrue(all.body().contains("width=\"300\""), all.body());
      // three features, of which the style draws those above 100 m
      assertTrue(all.body().contains("data-count=\"3\""), all.body());
      assertEquals(2, count(all.body(), "<use "), all.body());
      assertEquals(1, count(all.body(), "<polygon "), all.body());
      assertTrue(all.body().contains("data-id=\"2\""), all.body());

      Answer south = get(api, ITEMS, "f=svg&bbox=5,58,12,62");
      assertTrue(south.body().contains("data-count=\"2\""), south.body());
      // a filter applies as for items
      Answer one = get(api, ITEMS, "f=svg&name=Finse");
      assertTrue(one.body().contains("data-count=\"1\""), one.body());
      Answer cut = get(api, ITEMS, "f=svg&limit=1");
      assertTrue(cut.body().contains("data-truncated=\"true\""), cut.body());
      // in the projection itself, as the page asks
      Answer metres =
          get(
              api,
              ITEMS,
              "f=svg&bbox=500000,7900000,1300000,8700000"
                  + "&bbox-crs=http://www.opengis.net/def/crs/EPSG/0/3857");
      assertTrue(metres.body().contains("height=\"800\""), metres.body());
    }
  }

  /** Zoom levels of a MapLibre style are those of the web map, wherever one looks. */
  @Test
  void theStyleHidesByZoomLevel() throws IOException {
    Files.writeString(
        dir.resolve("zoomed.json"),
        "{\"version\":8,\"sources\":{},\"layers\":[{\"id\":\"a\",\"type\":\"circle\","
            + "\"source\":\"stations\",\"minzoom\":10,\"maxzoom\":15}]}");
    String styled = ", \"collections\": {\"stations\": {\"styles\": {\"z\": \"zoomed.json\"}}}";
    try (FeatureApi api = api(styled)) {
      // MapLibre zoom z is a web map's zoom z + 1, with 256 pixel tiles
      for (int zoom = 9; zoom <= 17; zoom++) {
        double half = 40075016.686 / 256 / Math.pow(2, zoom) * 400;
        double x = 1196684.9, y = 8380000;
        Answer picture =
            get(
                api,
                ITEMS,
                "f=svg&width=800&bbox-crs=http://www.opengis.net/def/crs/EPSG/0/3857&bbox="
                    + (x - half) + "," + (y - half) + "," + (x + half) + "," + (y + half));
        boolean shown = zoom >= 11 && zoom < 16;
        assertTrue(picture.body().contains("data-hidden=\"" + !shown + "\""), "zoom " + zoom);
      }
      // one feature is drawn at any scale
      assertEquals(1, count(get(api, ITEMS + "/2", "f=svg").body(), "<circle "));
    }
  }

  @Test
  void drawsOneFeature() throws IOException {
    try (FeatureApi api = api(STYLED)) {
      Answer finse = get(api, ITEMS + "/2", "f=svg");
      assertEquals(200, finse.status(), finse.body());
      assertTrue(finse.body().contains("width=\"400\""), finse.body());
      assertEquals(1, count(finse.body(), "<use "), finse.body());
      // in the middle of its own picture
      assertTrue(finse.body().contains("x=\"200\""), finse.body());
      assertEquals(404, get(api, ITEMS + "/99", "f=svg").status());
    }
  }

  @Test
  void withoutAStyleThereIsAPlainOne() throws IOException {
    try (FeatureApi api = api("")) {
      Answer all = get(api, ITEMS, "f=svg");
      assertEquals(3, count(all.body(), "<use "), all.body());
      assertEquals(200, get(api, ITEMS, "f=svg&style=default").status());
      assertTrue(get(api, "/collections/stations/legend", null).body().contains("stations"));
    }
  }

  @Test
  void givesTheLegend() throws IOException {
    try (FeatureApi api = api(STYLED)) {
      Answer legend = get(api, "/collections/stations/legend", "style=height&scale-denominator=5000");
      assertEquals(200, legend.status(), legend.body());
      assertTrue(legend.body().contains(">High</text>"), legend.body());
    }
  }

  @Test
  void showsAMapPage() throws IOException {
    try (FeatureApi api = api(STYLED)) {
      Answer page = get(api, ITEMS, "f=html&name=%22%3E%3Cscript%3E");
      assertEquals(200, page.status(), page.body());
      assertEquals("text/html;charset=utf-8", page.type());
      assertTrue(page.body().contains("<title>Weather &lt;stations></title>")
          || page.body().contains("<title>Weather &lt;stations&gt;</title>"), page.body());
      assertTrue(page.body().contains("http://localhost/api/assets/leaflet/leaflet.js"));
      assertTrue(
          page.body().contains("&quot;styles&quot;:[&quot;height&quot;]"), page.body());
      // what the request says stays inside the attribute
      assertEquals(2, count(page.body(), "<script"), page.body());
      assertTrue(page.body().contains("tile.openstreetmap.org"), page.body());
      String collection = get(api, "/collections/stations", null).body();
      assertTrue(collection.contains("items?f=html"), collection);
    }
    try (FeatureApi api = api(", \"background\": false")) {
      assertTrue(get(api, ITEMS, "f=html").body().contains("&quot;background&quot;:null"));
    }
  }

  @Test
  void showsSeveralCollectionsInOneMap() throws IOException {
    try (Dataset ds = Jdal.open(dir.resolve("stations.gpkg").toString(), true, Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "zones",
                  GeometryType.UNKNOWN,
                  SpatialReference.WGS84,
                  List.of(FieldDefn.of("name", FieldType.STRING))),
              Map.of());
      l.insert(
          Feature.builder(l.type())
              .geometry((Geometry) Wkt.read("POLYGON ((10 59, 11 59, 11 60, 10 59))"))
              .build());
    }
    Files.writeString(
        dir.resolve("zones.json"),
        "{\"version\":8,\"layers\":[{\"id\":\"a\",\"type\":\"fill\",\"source\":\"zones\"}]}");
    String styled =
        ", \"collections\": {\"stations\": {\"styles\": {\"height\": \"height.sld\"}},"
            + " \"zones\": {\"styles\": {\"plain\": \"zones.json\"}}}";
    try (FeatureApi api = api(styled)) {
      // those with styles, fills below symbols
      Answer page = get(api, "/map", null);
      assertEquals(200, page.status(), page.body());
      assertEquals("text/html;charset=utf-8", page.type());
      assertTrue(page.body().indexOf("/zones/items") < page.body().indexOf("/stations/items"));
      assertTrue(get(api, "/", null).body().contains("/api/map"));
      // named ones, in the order given
      Answer named = get(api, "/map", "collections=stations,zones&bbox=10,59,11,60&f=html");
      assertTrue(named.body().indexOf("/stations/items") < named.body().indexOf("/zones/items"));
      assertEquals(404, get(api, "/map", "collections=nothing").status());
      assertEquals(400, get(api, "/map", "f=json").status());
      assertEquals(400, get(api, "/map", "name=x").status());
    }
    try (FeatureApi api = api("")) {
      assertEquals(400, get(api, "/map", null).status());
      assertEquals(200, get(api, "/map", "collections=zones").status());
      assertFalse(get(api, "/", null).body().contains("/api/map"));
    }
  }

  @Test
  void servesTheFilesOfThePage() throws IOException {
    try (FeatureApi api = api("")) {
      for (String name : List.of("map.js", "map.css", "leaflet/leaflet.js", "leaflet/leaflet.css")) {
        assertEquals(200, get(api, "/assets/" + name, null).status(), name);
      }
      assertTrue(get(api, "/assets/leaflet/leaflet.js", null).body().contains("Leaflet 1.9.4"));
      assertEquals(404, get(api, "/assets/../map.html", null).status());
      assertEquals(404, get(api, "/assets/leaflet/LICENSE", null).status());
    }
  }

  @Test
  void refusesWhatMakesNoSense() throws IOException {
    try (FeatureApi api = api(STYLED)) {
      for (String query :
          List.of(
              "f=svg&offset=1",
              "f=svg&width=0",
              "f=svg&width=100000",
              "f=svg&style=nope",
              "f=svg&bbox=1,2,3",
              "f=svg&bbox=170,0,-170,10",
              "f=svg&bbox=10,0,10.001,80&width=4096",
              "f=svg&nothing=1",
              "f=html&nothing=1",
              "width=100")) {
        assertEquals(400, get(api, ITEMS, query).status(), query);
      }
      assertEquals(400, get(api, "/collections/stations", "f=svg").status());
    }
  }

  @Test
  void aStyleThatCannotBeReadStopsTheStart() throws IOException {
    var e =
        assertThrows(
            JdalException.class,
            () -> api(", \"collections\": {\"stations\": {\"styles\": {\"a\": \"none.sld\"}}}"));
    assertTrue(e.getMessage().contains("none.sld"), e.getMessage());
  }
}
