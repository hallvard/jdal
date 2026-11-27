///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 26+
//REPOS mavenlocal,mavencentral
//DEPS dev.jdal:jdal-cli:0.1.0-SNAPSHOT
//RUNTIME_OPTIONS --enable-native-access=ALL-UNNAMED

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.server.oapif.FeatureServer;
import dev.jdal.server.oapif.ServerOptions;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Runs OGC's conformance test suite for OGC API - Features (Part 1 Core and Part 2 CRS) against
 * jdal's server.
 *
 * <pre>
 * mvn -q install -DskipTests
 * jbang jbang/OapifConformance.java                      # generated test data
 * jbang jbang/OapifConformance.java data.gpkg roads      # your own source and layers
 * jbang jbang/OapifConformance.java --url http://host/   # a service that is already running
 * </pre>
 *
 * The suite is fetched from Maven Central and runs in a JVM of its own, so that its libraries do not
 * meet jdal's. Exit code: 0 all passed (skips allowed), 1 test failures, 2 the run did not work.
 */
public class OapifConformance {

  private static final String SUITE = "org.opengis.cite:ets-ogcapi-features10:";
  private static final String MAIN = "org.opengis.cite.ogcapifeatures10.TestNGController";
  private static final String USAGE =
      """
      usage: jbang jbang/OapifConformance.java [options] [SOURCE [LAYER...]]
        --url URL          test a running service instead of serving SOURCE
        --out DIR          where reports and the log go (default target/oapif-conformance)
        --suite VERSION    version of ets-ogcapi-features10 (default 1.9)""";

  public static void main(String[] args) {
    String url = null;
    String version = "1.9";
    Path out = Path.of("target", "oapif-conformance");
    List<String> rest = new ArrayList<>();
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case "-h", "--help" -> {
          System.out.println(USAGE);
          return;
        }
        case "--url", "--out", "--suite" -> {
          if (i + 1 == args.length) fail(args[i] + " needs a value\n" + USAGE);
          String value = args[++i];
          switch (args[i - 1]) {
            case "--url" -> url = value;
            case "--out" -> out = Path.of(value);
            default -> version = value;
          }
        }
        default -> {
          if (args[i].startsWith("-")) fail("unknown option " + args[i] + "\n" + USAGE);
          rest.add(args[i]);
        }
      }
    }
    if (url != null && !rest.isEmpty()) fail("--url and SOURCE exclude each other\n" + USAGE);
    int status;
    try {
      status = run(url, rest, version, out.toAbsolutePath());
    } catch (Exception e) {
      System.err.println("ERROR: " + e.getMessage());
      status = 2;
    }
    System.exit(status);
  }

  private static int run(String url, List<String> rest, String version, Path out) throws Exception {
    Path run = Files.createDirectories(out.resolve("run-" + System.currentTimeMillis()));
    if (url != null) return test(url, version, run);
    String source;
    if (rest.isEmpty()) {
      source = run.resolve("conformance.gpkg").toString();
      createData(source);
    } else {
      source = rest.getFirst();
    }
    ServerOptions options = ServerOptions.defaults().withPort(0);
    if (rest.size() > 1) options = options.withLayers(rest.subList(1, rest.size()));
    try (Dataset ds = Jdal.open(source);
        FeatureServer server = FeatureServer.start(ds, options)) {
      System.out.println(
          "Serving " + String.join(", ", server.collections()) + " at " + server.uri());
      return test(server.uri().toString(), version, run);
    }
  }

  /** Three layers of 45 features each, in a geographic, a projected and another geographic CRS. */
  private static void createData(String path) {
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      addLayer(ds, "places", 4326, GeometryType.POINT);
      addLayer(ds, "utm_places", 25833, GeometryType.POINT);
      addLayer(ds, "areas", 4258, GeometryType.POLYGON);
    }
  }

  private static void addLayer(Dataset ds, String name, int epsg, GeometryType type) {
    SpatialReference srs = SpatialReference.fromEpsg(epsg);
    Layer layer =
        ds.createLayer(
            FeatureType.of(
                name,
                type,
                srs,
                List.of(
                    FieldDefn.of("name", FieldType.STRING),
                    FieldDefn.of("pop", FieldType.INTEGER),
                    FieldDefn.of("updated", FieldType.DATETIME))),
            Map.of());
    var transformation = CoordinateTransformation.between(SpatialReference.WGS84, srs);
    for (int i = 0; i < 45; i++) {
      double x = 5 + (i % 9) * 2.0, y = 58 + (i / 9) * 2.0;
      Geometry g =
          type == GeometryType.POINT
              ? Point.xy(x, y)
              : Wkt.read(
                  String.format(
                      Locale.ROOT,
                      "POLYGON ((%f %f, %f %f, %f %f, %f %f))",
                      x, y, x + 1, y, x + 1, y + 1, x, y));
      layer.insert(
          Feature.builder(layer.type())
              .set("name", "n" + i)
              .set("pop", i * 100)
              .set("updated", OffsetDateTime.of(2020, 1, 1, 12, 0, 0, 0, ZoneOffset.UTC).plusDays(i))
              .geometry(transformation.transform(g))
              .build());
    }
  }

  private static int test(String url, String version, Path run) throws Exception {
    Path properties = run.resolve("test-run-props.xml");
    Files.writeString(
        properties,
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE properties SYSTEM "http://java.sun.com/dtd/properties.dtd">
        <properties version="1.0">
          <entry key="iut">%s</entry>
          <entry key="noofcollections">-1</entry>
        </properties>
        """
            .formatted(url.replace("&", "&amp;").replace("<", "&lt;")));
    Path log = run.resolve("suite.log");
    System.out.println("Running " + SUITE + version + " (log: " + log + ")");
    Process process =
        new ProcessBuilder(
                "jbang",
                "run",
                "--java",
                "21+",
                "--main",
                MAIN,
                SUITE + version + ":aio",
                "-o",
                run.toString(),
                properties.toString())
            .directory(run.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
    if (!process.waitFor(15, TimeUnit.MINUTES)) {
      process.destroyForcibly();
      throw new IOException("the test suite did not finish within 15 minutes, see " + log);
    }
    Path results;
    try (var files = Files.find(run, 4, (p, a) -> p.endsWith("testng-results.xml"))) {
      results =
          files
              .findFirst()
              .orElseThrow(() -> new IOException("the test suite gave no results, see " + log));
    }
    return report(results.toFile());
  }

  private static int report(File results) throws Exception {
    var factory = DocumentBuilderFactory.newInstance();
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    Element root = factory.newDocumentBuilder().parse(results).getDocumentElement();
    List<String> failures = new ArrayList<>();
    Map<String, Integer> skips = new LinkedHashMap<>();
    NodeList methods = root.getElementsByTagName("test-method");
    for (int i = 0; i < methods.getLength(); i++) {
      Element method = (Element) methods.item(i);
      if (method.getAttribute("is-config").equals("true")) continue;
      String name = method.getAttribute("name");
      switch (method.getAttribute("status")) {
        case "FAIL" -> failures.add(name + parameters(method) + "\n      " + message(method));
        case "SKIP" -> skips.merge(name + ": " + message(method), 1, Integer::sum);
        default -> {}
      }
    }
    int passed = Integer.parseInt(root.getAttribute("passed"));
    int failed = Integer.parseInt(root.getAttribute("failed"));
    int skipped = Integer.parseInt(root.getAttribute("skipped"));
    if (!skips.isEmpty()) {
      System.out.println("\nSkipped:");
      skips.forEach((text, n) -> System.out.println("  " + n + " x " + shorten(text)));
    }
    if (!failures.isEmpty()) {
      System.out.println("\nFailed:");
      failures.forEach(f -> System.out.println("  " + f));
    }
    System.out.printf(
        "%n%d passed, %d failed, %d skipped%nFull report: %s%n", passed, failed, skipped, results);
    if (passed == 0) return 2;
    return failed == 0 ? 0 : 1;
  }

  /** The test's arguments that say something, i.e. not the toString() of an object. */
  private static String parameters(Element method) {
    NodeList values = method.getElementsByTagName("value");
    List<String> out = new ArrayList<>();
    for (int i = 0; i < values.getLength(); i++) {
      String v = values.item(i).getTextContent().strip();
      if (!v.matches("[\\w.$]+@[0-9a-f]+") && !v.startsWith("{")) out.add(shorten(v));
    }
    return out.isEmpty() ? "" : " " + out;
  }

  private static String message(Element method) {
    NodeList messages = method.getElementsByTagName("message");
    return messages.getLength() == 0 ? "" : shorten(messages.item(0).getTextContent());
  }

  private static String shorten(String text) {
    String line = text.strip().replaceAll("\\s+", " ");
    return line.length() <= 200 ? line : line.substring(0, 197) + "...";
  }

  private static void fail(String message) {
    System.err.println(message);
    System.exit(2);
  }
}
