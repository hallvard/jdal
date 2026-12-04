package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import dev.jdal.core.Driver;
import dev.jdal.core.Jdal;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.core.SpatialFilter;
import dev.jdal.core.SpatialOp;
import dev.jdal.driver.geojson.GeoJson;
import dev.jdal.feature.Feature;
import dev.jdal.geom.CoordinateSequence;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.MultiPolygon;
import dev.jdal.geom.Polygon;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonNull;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import dev.jdal.srs.TransformException;
import dev.jdal.utils.Translate;
import dev.jdal.utils.TranslateOptions;
import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The features of several collections within an area, as one GeoPackage or GeoJSON document, with
 * the features related to them if asked for. Not part of OGC API - Features.
 *
 * @param collections what to take, in this order
 * @param area polygon in {@code areaSrs}, longitude or easting first, or null for everything
 * @param areaSrs CRS of {@code area}
 * @param target CRS of the copy, or null to keep each collection's (GeoPackage) or CRS84 (GeoJSON)
 * @param expand the links to follow from the features of each collection
 */
record Download(
    List<Collection> collections,
    Geometry area,
    SpatialReference areaSrs,
    Crs target,
    Format format,
    Map<Collection, Map<String, Expansion.Branch>> expand) {

  static final String MEDIA_TYPE = "application/geopackage+sqlite3";

  /** The formats, by the value of {@code f}. */
  enum Format {
    GPKG(MEDIA_TYPE, "gpkg"),
    GEOJSON(Response.GEOJSON, "geojson");

    final String mediaType;
    final String name;

    Format(String mediaType, String name) {
      this.mediaType = mediaType;
      this.name = name;
    }
  }

  private static final int MAX_VERTICES = 10_000;

  /** Parts that an edge of the area is cut into, so that it follows the projection. */
  private static final int STEPS = 32;

  /** Largest area (in degrees) that is projected for the store to filter with. */
  private static final double MAX_PROJECTED_AREA = 20;

  private static final Set<String> MEMBERS =
      Set.of("collections", "bbox", "bbox-crs", "area", "area-crs", "crs", "expand", "f");

  private static final String CRS84 = Crs.CRS84.uri();
  private static final String EPSG = "http://www.opengis.net/def/crs/EPSG/0/";

  /**
   * From the query parameters of a GET request: collections, bbox, bbox-crs, crs, expand and f.
   */
  static Download of(Map<String, String> parameters, Map<String, Collection> served) {
    var body = JsonObject.builder();
    parameters.forEach(
        (name, value) -> {
          switch (name) {
            case "collections", "expand" ->
                body.put(
                    name,
                    new JsonArray(
                        List.of(value.split(",", -1)).stream()
                            .map(s -> (JsonValue) JsonString.of(s))
                            .toList()));
            case "bbox" -> {
              List<JsonValue> numbers = new ArrayList<>();
              for (String n : value.split(",", -1)) try {
                numbers.add(JsonNumber.of(Double.parseDouble(n.strip())));
              } catch (IllegalArgumentException e) {
                throw ApiException.badParameter("bbox needs 4 numbers");
              }
              body.put(name, new JsonArray(numbers));
            }
            case "bbox-crs", "crs", "f" -> body.put(name, JsonString.of(value));
            default -> throw ApiException.badParameter("Unknown parameter: " + name);
          }
        });
    return of(body.build(), served);
  }

  /** From the JSON body of a POST request. */
  static Download of(JsonObject body, Map<String, Collection> served) {
    for (String member : body.members().keySet()) {
      if (!MEMBERS.contains(member)) throw ApiException.badParameter("Unknown member: " + member);
    }
    if (body.has("bbox") && body.has("area")) {
      throw ApiException.badParameter("Give bbox or area, not both");
    }
    Geometry area = null;
    SpatialReference areaSrs = null;
    if (body.has("bbox")) {
      String crs = text(body, "bbox-crs", CRS84);
      areaSrs = srs(crs);
      area = box(body.get("bbox"), swap(crs, areaSrs));
    } else if (body.has("area")) {
      String crs = text(body, "area-crs", CRS84);
      areaSrs = srs(crs);
      area = polygon(body.get("area"), swap(crs, areaSrs));
    }
    List<Collection> chosen = new ArrayList<>();
    if (body.has("collections")) {
      if (!(body.get("collections") instanceof JsonArray a) || a.size() == 0) {
        throw ApiException.badParameter("collections must be a list of collection ids");
      }
      for (JsonValue v : a) {
        Collection c = served.get(v.asString(""));
        if (c == null) throw ApiException.badParameter("No collection " + v.asString(v.toString()));
        if (area != null && !c.hasGeometry()) {
          throw ApiException.badParameter("Collection " + c.id() + " has no geometry");
        }
        if (!chosen.contains(c)) chosen.add(c);
      }
    } else {
      // all of them; those without geometry cannot be restricted to an area
      boolean restricted = area != null;
      served.values().stream().filter(c -> !restricted || c.hasGeometry()).forEach(chosen::add);
    }
    Crs target = null;
    if (body.has("crs")) {
      String uri = text(body, "crs", CRS84);
      SpatialReference srs = srs(uri);
      target = new Crs(uri, srs, swap(uri, srs));
    }
    Format format =
        switch (text(body, "f", Format.GPKG.name)) {
          case "gpkg" -> Format.GPKG;
          case "geojson", "json" -> Format.GEOJSON;
          default -> throw ApiException.badParameter("Unsupported format: " + text(body, "f", ""));
        };
    List<String> paths = new ArrayList<>();
    if (body.has("expand")) {
      if (!(body.get("expand") instanceof JsonArray a) || a.size() == 0) {
        throw ApiException.badParameter("expand must be a list of paths of links");
      }
      for (JsonValue v : a) paths.add(v.asString(""));
    }
    return new Download(chosen, area, areaSrs, target, format, Expansion.trees(paths, chosen));
  }

  private static String text(JsonObject body, String name, String fallback) {
    if (!body.has(name)) return fallback;
    if (body.get(name) instanceof JsonString s) return s.value();
    throw ApiException.badParameter(name + " must be a string");
  }

  /** CRS84 or an EPSG CRS, by URI. */
  private static SpatialReference srs(String uri) {
    if (uri.equals(CRS84)) return SpatialReference.WGS84;
    if (uri.startsWith(EPSG)) {
      try {
        return SpatialReference.fromEpsg(Integer.parseInt(uri.substring(EPSG.length())));
      } catch (RuntimeException e) {
        // reported below
      }
    }
    throw ApiException.badParameter("Unsupported CRS: " + uri);
  }

  /** Whether coordinates in this CRS are given northing (latitude) first. */
  private static boolean swap(String uri, SpatialReference srs) {
    return !uri.equals(CRS84) && srs.northingFirst();
  }

  private static Geometry box(JsonValue value, boolean swap) {
    if (!(value instanceof JsonArray a) || a.size() != 4) {
      throw ApiException.badParameter("bbox needs 4 numbers");
    }
    double[] v = new double[4];
    for (int i = 0; i < 4; i++) {
      try {
        v[i] = ((JsonNumber) a.get(i)).doubleValue();
      } catch (ClassCastException | NumberFormatException e) {
        throw ApiException.badParameter("bbox needs 4 numbers");
      }
      if (!Double.isFinite(v[i])) throw ApiException.badParameter("bbox needs 4 numbers");
    }
    double minX = v[swap ? 1 : 0], minY = v[swap ? 0 : 1];
    double maxX = v[swap ? 3 : 2], maxY = v[swap ? 2 : 3];
    if (minX > maxX || minY > maxY) {
      throw ApiException.badParameter("bbox has its minimum above its maximum");
    }
    return Polygon.of(
        CoordinateSequence.xy(
            minX, minY, maxX, minY, maxX, maxY, minX, maxY, minX, minY));
  }

  private static Geometry polygon(JsonValue value, boolean swap) {
    Geometry g;
    try {
      g = GeoJson.geometry(value);
    } catch (IllegalArgumentException e) {
      throw ApiException.badParameter("area is not a GeoJSON geometry: " + e.getMessage());
    }
    List<Polygon> parts =
        g instanceof Polygon p ? List.of(p) : g instanceof MultiPolygon m ? m.parts() : List.of();
    int vertices = 0;
    for (Polygon p : parts) {
      for (CoordinateSequence ring : p.rings()) {
        vertices += ring.size();
        int last = ring.size() - 1;
        if (ring.size() < 4 || ring.x(0) != ring.x(last) || ring.y(0) != ring.y(last)) {
          throw ApiException.badParameter("A ring of area is not closed");
        }
      }
    }
    if (parts.isEmpty() || g.isEmpty()) {
      throw ApiException.badParameter("area must be a Polygon or MultiPolygon");
    }
    if (vertices > MAX_VERTICES) {
      throw ApiException.badParameter("area has more than " + MAX_VERTICES + " vertices");
    }
    return swap ? g.swapXY() : g;
  }

  /**
   * Writes the file in a directory of its own.
   *
   * @param limit the most features it may hold; in GeoJSON a feature counts each time it occurs
   * @param base the URL that links in GeoJSON start with
   * @return the file; the caller removes it and its directory
   */
  Path write(Dataset source, ServerOptions options, long limit, String base) {
    Driver gpkg =
        format == Format.GPKG
            ? Jdal.driver("GPKG")
                .orElseThrow(() -> ApiException.notFound("This server has no GeoPackage driver"))
            : null;
    Path file = null;
    boolean done = false;
    try {
      file = Files.createTempDirectory("jdal-download-").resolve("download." + format.name);
      if (format == Format.GEOJSON) {
        writeGeoJson(file, options, limit, base);
      } else {
        try (Dataset out = gpkg.create(file.toString(), Map.of())) {
          if (expand.isEmpty()) copy(source, out, options, limit);
          else copyExpanded(out, options, limit);
        }
      }
      done = true;
      return file;
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    } catch (TransformException e) {
      throw ApiException.badParameter("The area or the features cannot be transformed");
    } finally {
      if (!done) delete(file);
    }
  }

  /** The chosen collections, copied as they are read. */
  private void copy(Dataset source, Dataset out, ServerOptions options, long limit)
      throws TransformException {
    long left = limit;
    for (Collection c : collections) {
      // one more than may be taken shows that there is too much
      Restriction r = restriction(c);
      TranslateOptions o =
          translation(c, options).withLayers(List.of(c.layer().name())).withLimit(left + 1);
      if (r.spatial() != null) o = o.withSpatialFilter(r.spatial());
      if (r.where() != null) o = o.withWhere(r.where());
      long copied = Translate.translate(source, out, o);
      if (copied > left) throw tooMany(limit);
      left -= copied;
    }
  }

  /** The chosen collections and what their features lead to, each feature once. */
  private void copyExpanded(Dataset out, ServerOptions options, long limit)
      throws TransformException {
    var gathered = new Expansion(limit, () -> tooMany(limit));
    collections.forEach(gathered::declare);
    expand.values().forEach(gathered::declare);
    for (Collection c : collections) {
      List<Expansion.Node> roots = roots(c, gathered, limit);
      gathered.expand(roots, expand.getOrDefault(c, Map.of()));
    }
    for (var e : gathered.features().entrySet()) {
      Collection c = e.getKey();
      Stream<Feature> features = e.getValue().values().stream();
      // such fids may only number the rows of one answer: the copy numbers them anew
      if (c.layer().idField().isPresent()) features = features.map(f -> f.withFid(Feature.NO_FID));
      Translate.copy(c.layer(), features, out, translation(c, options));
    }
    for (Layer table : gathered.tables()) {
      Translate.copy(
          table,
          gathered.pairs(table).stream().map(f -> f.withFid(Feature.NO_FID)),
          out,
          TranslateOptions.defaults());
    }
  }

  /** The features of a chosen collection that are in the area. */
  private List<Expansion.Node> roots(Collection c, Expansion gathered, long limit)
      throws TransformException {
    Restriction r = restriction(c);
    Query query = new Query(null, r.where(), -1, null, r.spatial());
    try (Stream<Feature> s = c.layer().features(query)) {
      return s.map(f -> gathered.add(c, f)).toList();
    }
  }

  /**
   * One feature collection; each feature says which collection it is of, and expanded links have
   * the related features in their properties.
   */
  private void writeGeoJson(Path file, ServerOptions options, long limit, String base)
      throws IOException, TransformException {
    Crs crs = target != null ? target : Crs.CRS84;
    var gathered = new Expansion(limit, () -> tooMany(limit));
    long[] written = {0};
    long returned = 0;
    try (Writer out = Files.newBufferedWriter(file)) {
      out.write("{\"type\":\"FeatureCollection\",\"features\":[");
      for (Collection c : collections) {
        Map<String, Expansion.Branch> tree = expand.getOrDefault(c, Map.of());
        List<Expansion.Node> roots = roots(c, gathered, limit);
        gathered.expand(roots, tree);
        for (Expansion.Node root : roots) {
          if (returned++ > 0) out.write(",");
          Json.writeTo(encode(root, tree, crs, base, written, limit), out);
        }
      }
      out.write("],\"numberReturned\":" + returned + "}");
    }
  }

  private JsonObject encode(
      Expansion.Node node,
      Map<String, Expansion.Branch> tree,
      Crs crs,
      String base,
      long[] written,
      long limit) {
    if (++written[0] > limit) throw tooMany(limit);
    var members = new LinkedHashMap<String, JsonValue>();
    members.put("collection", JsonString.of(node.collection.id()));
    members.putAll(Api.encode(node.collection, node.feature, crs, base).members());
    if (!tree.isEmpty()) {
      var properties = new LinkedHashMap<String, JsonValue>();
      if (members.get("properties") instanceof JsonObject o) properties.putAll(o.members());
      tree.forEach(
          (name, branch) -> {
            List<JsonValue> related = new ArrayList<>();
            for (Expansion.Node other : node.related.getOrDefault(name, List.of())) {
              related.add(
                  encode(other, branch.from(other.collection), crs, base, written, limit));
            }
            // a link by a field here leads to one feature, the other kinds to many
            properties.put(
                name,
                branch.link().definition().field() == null
                    ? new JsonArray(related)
                    : related.isEmpty() ? JsonNull.INSTANCE : related.getFirst());
          });
      members.put("properties", new JsonObject(properties));
    }
    return new JsonObject(members);
  }

  private ApiException tooMany(long limit) {
    return ApiException.badParameter(
        "More than "
            + limit
            + " features: choose a smaller area or fewer collections"
            + (expand.isEmpty() ? "" : ", or expand less"));
  }

  static void delete(Path file) {
    if (file == null) return;
    try {
      Files.deleteIfExists(file);
      Files.deleteIfExists(file.getParent());
    } catch (IOException e) {
      System.getLogger(Download.class.getName())
          .log(System.Logger.Level.WARNING, "Cannot remove " + file, e);
    }
  }

  /** How the features of a collection are copied. */
  private TranslateOptions translation(Collection c, ServerOptions options) {
    TranslateOptions o = TranslateOptions.defaults();
    if (options.sourceSrs() != null) o = o.withSourceSrs(options.sourceSrs());
    if (target != null && c.hasGeometry()) {
      o = o.withTargetSrs(target.srs());
      if (c.layer().type().srs() == null) o = o.withSourceSrs(c.srs());
    }
    return o;
  }

  /** Which features of a collection are in the area; null where nothing restricts. */
  private record Restriction(SpatialFilter spatial, Predicate<Feature> where) {}

  private Restriction restriction(Collection c) throws TransformException {
    if (area == null) return new Restriction(null, null);
    if (c.srs().isSame(areaSrs)) return new Restriction(intersects(area), null);
    Envelope degrees =
        CoordinateTransformation.between(areaSrs, SpatialReference.WGS84)
            .transform(densify(area))
            .envelope();
    if (degrees.width() <= MAX_PROJECTED_AREA && degrees.height() <= MAX_PROJECTED_AREA) {
      Geometry there =
          CoordinateTransformation.between(areaSrs, c.srs()).transform(densify(area));
      return new Restriction(intersects(there), null);
    }
    // a large area can turn into nonsense in a projected CRS: bring the features to the area
    CoordinateTransformation back = CoordinateTransformation.between(c.srs(), areaSrs);
    SpatialFilter here = intersects(area);
    Predicate<Feature> inside =
        f -> {
          if (f.geometry() == null) return false;
          try {
            return here.test(back.transform(f.geometry()));
          } catch (TransformException e) {
            return false; // outside the area's CRS, so not in the area
          }
        };
    return new Restriction(null, inside);
  }

  private static SpatialFilter intersects(Geometry g) {
    return new SpatialFilter(SpatialOp.INTERSECTS, g);
  }

  /** The polygon or multipolygon with points added along its edges. */
  private static Geometry densify(Geometry g) {
    if (g instanceof MultiPolygon m) {
      return MultiPolygon.of(m.parts().stream().map(p -> (Polygon) densify(p)).toList());
    }
    List<CoordinateSequence> rings = new ArrayList<>();
    for (CoordinateSequence ring : ((Polygon) g).rings()) {
      // long rings are detailed enough already
      int steps = ring.size() > 100 ? 1 : STEPS;
      double[] out = new double[((ring.size() - 1) * steps + 1) * 2];
      int k = 0;
      for (int i = 0; i < ring.size() - 1; i++) {
        for (int j = 0; j < steps; j++) {
          out[k++] = ring.x(i) + (ring.x(i + 1) - ring.x(i)) * j / steps;
          out[k++] = ring.y(i) + (ring.y(i + 1) - ring.y(i)) * j / steps;
        }
      }
      out[k++] = ring.x(ring.size() - 1);
      out[k] = ring.y(ring.size() - 1);
      rings.add(CoordinateSequence.xy(out));
    }
    return Polygon.of(
        rings.getFirst(), rings.subList(1, rings.size()).toArray(CoordinateSequence[]::new));
  }
}
