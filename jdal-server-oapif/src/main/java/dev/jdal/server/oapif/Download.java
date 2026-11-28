package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import dev.jdal.core.Driver;
import dev.jdal.core.Jdal;
import dev.jdal.core.SpatialFilter;
import dev.jdal.core.SpatialOp;
import dev.jdal.driver.geojson.GeoJson;
import dev.jdal.feature.Feature;
import dev.jdal.geom.CoordinateSequence;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.MultiPolygon;
import dev.jdal.geom.Polygon;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.server.oapif.FeatureServer.ApiException;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import dev.jdal.srs.TransformException;
import dev.jdal.utils.Translate;
import dev.jdal.utils.TranslateOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The features of several collections within an area, as one GeoPackage. Not part of OGC API -
 * Features.
 *
 * @param collections what to take, in this order
 * @param area polygon in {@code areaSrs}, longitude or easting first, or null for everything
 * @param areaSrs CRS of {@code area}
 * @param target CRS of the copy, or null to keep each collection's
 */
record Download(
    List<Collection> collections, Geometry area, SpatialReference areaSrs, SpatialReference target) {

  static final String MEDIA_TYPE = "application/geopackage+sqlite3";

  private static final int MAX_VERTICES = 10_000;

  /** Parts that an edge of the area is cut into, so that it follows the projection. */
  private static final int STEPS = 32;

  /** Largest area (in degrees) that is projected for the store to filter with. */
  private static final double MAX_PROJECTED_AREA = 20;

  private static final Set<String> MEMBERS =
      Set.of("collections", "bbox", "bbox-crs", "area", "area-crs", "crs");

  private static final String CRS84 = Crs.CRS84.uri();
  private static final String EPSG = "http://www.opengis.net/def/crs/EPSG/0/";

  /** From the query parameters of a GET request: collections, bbox, bbox-crs and crs. */
  static Download of(Map<String, String> parameters, Map<String, Collection> served) {
    var body = JsonObject.builder();
    parameters.forEach(
        (name, value) -> {
          switch (name) {
            case "collections" ->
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
            case "bbox-crs", "crs" -> body.put(name, JsonString.of(value));
            case "f" -> {}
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
    SpatialReference target = body.has("crs") ? srs(text(body, "crs", CRS84)) : null;
    return new Download(chosen, area, areaSrs, target);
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
   * Writes the GeoPackage in a directory of its own.
   *
   * @param limit the most features it may hold
   * @return the file; the caller removes it and its directory
   */
  Path write(Dataset source, ServerOptions options, long limit) {
    Driver gpkg =
        Jdal.driver("GPKG")
            .orElseThrow(() -> ApiException.notFound("This server has no GeoPackage driver"));
    Path file = null;
    boolean done = false;
    try {
      file = Files.createTempDirectory("jdal-download-").resolve("download.gpkg");
      long left = limit;
      try (Dataset out = gpkg.create(file.toString(), Map.of())) {
        for (Collection c : collections) {
          // one more than may be taken shows that there is too much
          long copied = Translate.translate(source, out, translation(c, options, left + 1));
          if (copied > left) {
            throw ApiException.badParameter(
                "More than " + limit + " features: choose a smaller area or fewer collections");
          }
          left -= copied;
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

  private TranslateOptions translation(Collection c, ServerOptions options, long limit) {
    TranslateOptions o =
        TranslateOptions.defaults().withLayers(List.of(c.layer().name())).withLimit(limit);
    if (options.sourceSrs() != null) o = o.withSourceSrs(options.sourceSrs());
    if (target != null && c.hasGeometry()) {
      o = o.withTargetSrs(target);
      if (c.layer().type().srs() == null) o = o.withSourceSrs(c.srs());
    }
    if (area == null) return o;
    if (c.srs().isSame(areaSrs)) return o.withSpatialFilter(intersects(area));
    Envelope degrees =
        CoordinateTransformation.between(areaSrs, SpatialReference.WGS84)
            .transform(densify(area))
            .envelope();
    if (degrees.width() <= MAX_PROJECTED_AREA && degrees.height() <= MAX_PROJECTED_AREA) {
      Geometry there =
          CoordinateTransformation.between(areaSrs, c.srs()).transform(densify(area));
      return o.withSpatialFilter(intersects(there));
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
    return o.withWhere(inside);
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
