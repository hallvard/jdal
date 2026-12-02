package dev.jdal.server.oapif;

import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.geom.Polygon;
import dev.jdal.geom.CoordinateSequence;
import dev.jdal.core.SpatialOp;
import dev.jdal.core.SpatialFilter;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FieldDefn;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import dev.jdal.srs.TransformException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * A layer published as a collection, with the conversions between its CRS and those of the API. Not
 * thread safe, like the layer.
 */
final class Collection {

  /** Largest box (in degrees) that is projected into the data's CRS. */
  private static final double MAX_PROJECTED_BOX = 20;

  /** Longest part (in degrees, roughly) of a projected box's side. */
  private static final double STEP_DEGREES = 0.05;

  private final Layer layer;
  private final String id;

  /** CRS of the data; WGS 84 if the layer does not say. */
  private final SpatialReference srs;

  private final Map<String, Crs> supported = new LinkedHashMap<>();
  private List<Links.Link> links = List.of();
  private CollectionDescription description = CollectionDescription.NONE;
  private Crs storage;
  private final Map<String, Optional<Envelope>> extents; // by collection id

  Collection(
      Layer layer,
      SpatialReference declared,
      List<SpatialReference> extra,
      Map<String, Optional<Envelope>> extents) {
    this.extents = extents;
    this.layer = layer;
    this.id = layer.name();
    this.srs = declared == null ? SpatialReference.WGS84 : declared;
    add(Crs.CRS84);
    if (!hasGeometry()) return;
    if (srs.isSame(SpatialReference.WGS84)) {
      storage = Crs.CRS84;
    } else if (srs.epsg() > 0) {
      storage = Crs.epsg(srs);
    }
    // fails now, not on a request, if the data cannot be transformed
    CoordinateTransformation.between(srs, SpatialReference.WGS84);
    add(Crs.epsg(SpatialReference.WGS84));
    add(Crs.epsg(SpatialReference.fromEpsg(3857)));
    if (storage != null) add(storage);
    for (SpatialReference s : extra) {
      CoordinateTransformation.between(srs, s);
      add(Crs.epsg(s));
    }
  }

  private void add(Crs crs) {
    supported.put(crs.uri(), crs);
  }

  String id() {
    return id;
  }

  List<Links.Link> links() {
    return links;
  }

  /** Set once, when all collections are there. */
  void links(List<Links.Link> value) {
    links = value;
  }

  /** The link that items take as a parameter of this name, ignoring case. */
  Optional<Links.Link> linkParameter(String name) {
    return links.stream()
        .filter(l -> l.parameter() && l.name().equalsIgnoreCase(name))
        .findFirst();
  }

  CollectionDescription description() {
    return description;
  }

  /** Set once, when all collections and their links are there. */
  void description(CollectionDescription value) {
    description = value;
  }

  /** The title of the collection: the configured one, or the id. */
  String title() {
    return description.title() != null ? description.title() : id;
  }

  Layer layer() {
    return layer;
  }

  /** CRS of the data; WGS 84 if the layer does not say. */
  SpatialReference srs() {
    return srs;
  }

  boolean hasGeometry() {
    return !layer.type().geomFields().isEmpty();
  }

  /**
   * The attribute fields that clients may filter on: all that can be compared with a value, except
   * those named like a parameter of the API. The queryables document, the OpenAPI document and the
   * parameters of {@code items} all follow this list, so configuring it belongs here.
   */
  List<FieldDefn> queryables() {
    return layer.type().fields().stream()
        .filter(PropertyFilter::filterable)
        .filter(field -> !Api.ITEMS_PARAMETERS.contains(field.name()))
        .toList();
  }

  /** The queryable with this name, ignoring case as field names do. */
  Optional<FieldDefn> queryable(String name) {
    return queryables().stream().filter(q -> q.name().equalsIgnoreCase(name)).findFirst();
  }

  /** The CRS the data is stored in, or null if it has no URI. */
  Crs storageCrs() {
    return storage;
  }

  List<String> crsUris() {
    return List.copyOf(supported.keySet());
  }

  /** The supported CRS with this URI. */
  Optional<Crs> crs(String uri) {
    return Optional.ofNullable(supported.get(uri));
  }

  /** The feature's first geometry in {@code target}, in the axis order of that CRS. */
  Geometry geometry(Feature f, Crs target) {
    Geometry g = f.geometry();
    if (g == null) return null;
    g = CoordinateTransformation.between(srs, target.srs()).transform(g);
    return target.swap() ? g.swapXY() : g;
  }

  /** The extent in CRS84, computed on first use. */
  Optional<Envelope> extent() {
    Optional<Envelope> extent = extents.get(id);
    if (extent == null) {
      Optional<Envelope> e = hasGeometry() ? layer.extent() : Optional.empty();
      extent =
          srs.isSame(SpatialReference.WGS84)
              ? e
              : e.map(box -> project(box, srs, SpatialReference.WGS84));
      extents.put(id, extent);
    }
    return extent;
  }

  /**
   * Restricts {@code query} to the features intersecting a box given as x, y in {@code boxSrs}.
   * {@code minX > maxX} means a box in longitude and latitude that crosses the antimeridian.
   */
  Query restrict(
      Query query, SpatialReference boxSrs, double minX, double minY, double maxX, double maxY) {
    boolean wraps = minX > maxX;
    boolean same = srs.isSame(boxSrs);
    if (!wraps && same) return query.withBbox(new Envelope(minX, minY, maxX, maxY));
    // In another CRS the box is a polygon with bent sides, which the store can test by itself, and
    // so also count. Not where projecting it is not well behaved: a box covering much of the world
    // can turn into nonsense in a projected CRS and lose features.
    if (!wraps && minX < maxX && minY < maxY) {
      try {
        Envelope box = new Envelope(minX, minY, maxX, maxY);
        Envelope degrees = project(box, boxSrs, SpatialReference.WGS84);
        if (degrees.width() <= MAX_PROJECTED_BOX && degrees.height() <= MAX_PROJECTED_BOX) {
          Geometry area =
              CoordinateTransformation.between(boxSrs, srs).transform(outline(box, degrees));
          return query.withSpatial(new SpatialFilter(SpatialOp.INTERSECTS, area));
        }
      } catch (TransformException e) {
        // outside a projection: the features are tested one by one
      }
    }
    Envelope west = new Envelope(minX, minY, wraps ? 180 : maxX, maxY);
    Envelope east = wraps ? new Envelope(-180, minY, maxX, maxY) : west;
    CoordinateTransformation toBox = CoordinateTransformation.between(srs, boxSrs);
    Predicate<Feature> inside =
        f -> {
          if (f.geometry() == null) return false;
          try {
            Envelope e = toBox.transform(f.geometry()).envelope();
            return e.intersects(west) || e.intersects(east);
          } catch (TransformException ex) {
            return false; // outside the area of the box's CRS, so not in the box
          }
        };
    return query.withFilter(query.filter() == null ? inside : query.filter().and(inside));
  }

  /** The box as a polygon with points close enough along its sides to follow them when projected. */
  private static Geometry outline(Envelope box, Envelope degrees) {
    int steps =
        (int) Math.max(8, Math.ceil(Math.max(degrees.width(), degrees.height()) / STEP_DEGREES));
    double[] ring = new double[(4 * steps + 1) * 2];
    double[][] corners = {
      {box.minX(), box.minY()}, {box.maxX(), box.minY()},
      {box.maxX(), box.maxY()}, {box.minX(), box.maxY()}
    };
    int k = 0;
    for (int side = 0; side < 4; side++) {
      double[] from = corners[side], to = corners[(side + 1) % 4];
      for (int i = 0; i < steps; i++) {
        ring[k++] = from[0] + (to[0] - from[0]) * i / steps;
        ring[k++] = from[1] + (to[1] - from[1]) * i / steps;
      }
    }
    ring[k++] = corners[0][0];
    ring[k] = corners[0][1];
    return Polygon.of(CoordinateSequence.xy(ring));
  }

  /** The envelope of a box after transformation, following its edges as they bend. */
  private static Envelope project(Envelope box, SpatialReference from, SpatialReference to) {
    CoordinateTransformation t = CoordinateTransformation.between(from, to);
    int steps = 32;
    Envelope result = Envelope.EMPTY;
    double[] c = new double[3];
    for (int i = 0; i <= steps; i++) {
      for (int j = 0; j <= steps; j++) {
        c[0] = box.minX() + box.width() * i / steps;
        c[1] = box.minY() + box.height() * j / steps;
        c[2] = 0;
        t.transform(c);
        result = result.expandToInclude(c[0], c[1]);
      }
    }
    return result;
  }
}
