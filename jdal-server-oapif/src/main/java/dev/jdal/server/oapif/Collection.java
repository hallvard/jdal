package dev.jdal.server.oapif;

import dev.jdal.core.Layer;
import dev.jdal.core.Query;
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

  /** Largest box (in degrees) that is projected to preselect features. */
  private static final double MAX_PROJECTED_BOX = 20;

  private final Layer layer;
  private final String id;

  /** CRS of the data; WGS 84 if the layer does not say. */
  private final SpatialReference srs;

  private final Map<String, Crs> supported = new LinkedHashMap<>();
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
    Query q = query.withFilter(query.filter() == null ? inside : query.filter().and(inside));
    // Let the store preselect, but only where projecting the box is well behaved: a box covering
    // much of the world can turn into nonsense in a projected CRS and lose features.
    if (!wraps && !same) {
      try {
        Envelope degrees = project(west, boxSrs, SpatialReference.WGS84);
        if (degrees.width() <= MAX_PROJECTED_BOX && degrees.height() <= MAX_PROJECTED_BOX) {
          q = q.withBbox(project(west, boxSrs, srs));
        }
      } catch (TransformException e) {
        // outside the projection: the filter alone gives the answer
      }
    }
    return q;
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
