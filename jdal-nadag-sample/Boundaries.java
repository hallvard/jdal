///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//REPOS mavenlocal,mavencentral
//DEPS dev.jdal:jdal-cli:0.1.0-SNAPSHOT
//RUNTIME_OPTIONS --enable-native-access=ALL-UNNAMED

import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.core.Layer;
import dev.jdal.driver.geojson.GeoJson;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.MultiPolygon;
import dev.jdal.geom.Polygon;
import dev.jdal.http.Http;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Writes the boundaries of all kommuner and fylker, from Kartverket's API, to a GeoPackage with the
 * layers {@code kommune} and {@code fylke}, for the {@code areas} of an API configuration.
 *
 * <pre>
 * mvn -q install -DskipTests                           # once, in the root
 * jbang Boundaries.java [--if-missing] [FILE [EPSG]]   # default: grenser.gpkg 25833
 * mvn -q process-classes -Pboundaries -pl jdal-nadag-sample    # the same, from the root, if missing
 * </pre>
 *
 * Run it again after boundaries or numbers have changed; the file is replaced when all of it has been
 * read.
 */
public class Boundaries {

  private static final String API = "https://api.kartverket.no/kommuneinfo/v1";

  /** A kind of area: its layer, the resource that lists it, and the fields that the list gives. */
  private record Kind(String layer, String resource, String id, List<String> names) {}

  public static void main(String[] arguments) throws Exception {
    var args = new ArrayList<>(List.of(arguments));
    boolean ifMissing = args.remove("--if-missing");
    Path file = Path.of(args.isEmpty() ? "grenser.gpkg" : args.get(0)).toAbsolutePath();
    int epsg = args.size() > 1 ? Integer.parseInt(args.get(1)) : 25833;
    if (ifMissing && Files.exists(file)) {
      System.out.println(file + " is there already");
      return;
    }
    Path directory = Files.createTempDirectory(file.getParent(), ".boundaries-");
    Path partial = directory.resolve("boundaries.gpkg");
    try {
      try (Dataset out = Jdal.create("GPKG", partial.toString(), Map.of())) {
        write(
            out,
            new Kind(
                "kommune",
                "kommuner",
                "kommunenummer",
                List.of("kommunenavn", "kommunenavnNorsk")),
            epsg);
        write(out, new Kind("fylke", "fylker", "fylkesnummer", List.of("fylkesnavn")), epsg);
      }
      Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
      System.out.println("Wrote " + file);
    } finally {
      try (var left = Files.walk(directory)) {
        left.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
      }
    }
  }

  private static void write(Dataset out, Kind kind, int epsg) throws IOException {
    var fields = new ArrayList<FieldDefn>();
    fields.add(FieldDefn.of(kind.id(), FieldType.STRING));
    kind.names().forEach(n -> fields.add(FieldDefn.of(n, FieldType.STRING)));
    Layer layer =
        out.createLayer(
            FeatureType.of(
                kind.layer(), GeometryType.MULTIPOLYGON, SpatialReference.fromEpsg(epsg), fields),
            Map.of());
    if (!(get("/" + kind.resource()) instanceof JsonArray all) || all.size() == 0) {
      throw new IOException("No list of " + kind.resource());
    }
    var features = new ArrayList<Feature>();
    for (JsonValue v : all) {
      JsonObject area = (JsonObject) v;
      String number = text(area, kind.id());
      var builder = Feature.builder(layer.type()).set(kind.id(), number);
      for (String name : kind.names()) builder.set(name, text(area, name));
      JsonObject boundary =
          (JsonObject) get("/" + kind.resource() + "/" + number + "/omrade?utkoordsys=" + epsg);
      Geometry g = GeoJson.geometry(boundary.get("omrade"));
      if (g instanceof Polygon p) g = MultiPolygon.of(List.of(p));
      features.add(builder.geometry(g).build());
      System.out.print("\r" + kind.layer() + ": " + features.size() + " of " + all.size());
    }
    System.out.println();
    for (Feature f : features) layer.insert(f);
  }

  private static String text(JsonObject o, String member) throws IOException {
    if (o.get(member) instanceof JsonString s) return s.value();
    throw new IOException("No " + member + " in " + o);
  }

  private static JsonValue get(String path) throws IOException {
    Http.Response r = Http.global().get(API + path);
    if (!r.ok()) throw new IOException(API + path + ": HTTP " + r.status());
    return Json.parse(r.text());
  }
}
