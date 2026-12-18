package dev.jdal.utils;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.Geometry;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Copies layers between datasets, optionally reprojecting and filtering (the core of {@code
 * ogr2ogr}).
 */
public final class Translate {

  private Translate() {}

  /**
   * Opens {@code source}, writes {@code destination} and returns the number of features written.
   */
  public static long translate(String source, String destination, TranslateOptions options) {
    return translate(source, destination, options, UnaryOperator.identity());
  }

  /**
   * As {@link #translate(String, String, TranslateOptions)}, reading the source through {@code view}
   * (e.g. a renaming of layers and fields). The options' layer names are those of the view.
   */
  public static long translate(
      String source, String destination, TranslateOptions options, UnaryOperator<Dataset> view) {
    final String target = dev.jdal.vsi.Vsi.expandHome(destination);
    try (Dataset opened = Jdal.open(source, false, options.openOptions())) {
      Dataset src = view.apply(opened); // before the destination: a failure leaves nothing behind
      Driver driver =
          options.driver() != null
              ? Jdal.driver(options.driver())
                  .orElseThrow(() -> new JdalException("Unknown driver " + options.driver()))
              : Jdal.driverForOutput(target)
                  .orElseThrow(() -> new JdalException("Cannot guess output format of " + target));
      if (options.append() && dev.jdal.vsi.Vsi.global().exists(target)) {
        try (Dataset dst = Jdal.open(target, true, options.datasetOptions())) {
          return translate(src, dst, options);
        }
      }
      if (!driver.canCreate())
        throw new JdalException("Driver " + driver.name() + " cannot create datasets");
      try (Dataset dst = driver.create(target, options.datasetOptions())) {
        return translate(src, dst, options);
      }
    }
  }

  /** Copies the selected layers of {@code src} into new layers of {@code dst}. */
  public static long translate(Dataset src, Dataset dst, TranslateOptions options) {
    List<Layer> layers = new ArrayList<>();
    if (options.layers().isEmpty()) layers.addAll(src.layers());
    else for (String n : options.layers()) layers.add(src.requireLayer(n));
    long total = 0;
    for (Layer l : layers) {
      total += copyLayer(l, dst, options, layers.size() == 1);
    }
    return total;
  }

  private static long copyLayer(Layer source, Dataset dst, TranslateOptions o, boolean single) {
    try (Stream<Feature> s = source.features(o.query())) {
      return copy(source, s, dst, o, single);
    }
  }

  /**
   * Copies these features of {@code source} into a new layer of {@code dst}, as a translation does
   * with those that it selects: of the options, those about the output and the CRS apply, not those
   * that select.
   */
  public static long copy(
      Layer source, Stream<Feature> features, Dataset dst, TranslateOptions options) {
    return copy(source, features, dst, options, true);
  }

  /**
   * As {@link #copy(Layer, Stream, Dataset, TranslateOptions)}, for features that come one by one:
   * the new layer is made at once, to be written to and then finished.
   */
  public static LayerCopy into(Layer source, Dataset dst, TranslateOptions options) {
    return into(source, dst, options, true);
  }

  /** A layer that is being copied to; see {@link #into}. */
  public static final class LayerCopy {
    private final Layer out;
    private final List<CoordinateTransformation> transforms;
    private final int[] from; // the source field of each field of the layer, or -1; null: all

    private LayerCopy(Layer out, List<CoordinateTransformation> transforms, int[] from) {
      this.out = out;
      this.transforms = transforms;
      this.from = from;
    }

    /** Writes a feature of the source. */
    public void write(Feature f) throws dev.jdal.srs.TransformException {
      List<Geometry> gs = new ArrayList<>(f.geometries().size());
      for (int i = 0; i < f.geometries().size(); i++) {
        Geometry g = f.geometry(i);
        CoordinateTransformation t = transforms.get(i);
        gs.add(g == null ? null : t == null ? g : t.transform(g));
      }
      List<Object> values = f.values();
      if (from != null) {
        values = new ArrayList<>(from.length);
        for (int i : from) values.add(i < 0 ? null : f.values().get(i));
      }
      out.insert(new Feature(out.type(), from == null ? f.fid() : Feature.NO_FID, values, gs));
    }

    /** Called once, after the last feature. */
    public void finish() {
      out.sync();
    }
  }

  private static long copy(
      Layer source, Stream<Feature> features, Dataset dst, TranslateOptions o, boolean single) {
    LayerCopy copy = into(source, dst, o, single);
    long n = 0;
    for (var it = features.iterator(); it.hasNext(); ) {
      copy.write(it.next());
      n++;
    }
    copy.finish();
    return n;
  }

  private static LayerCopy into(Layer source, Dataset dst, TranslateOptions o, boolean single) {
    FeatureType st = source.type();
    List<GeomFieldDefn> geomFields = new ArrayList<>();
    List<CoordinateTransformation> transforms = new ArrayList<>();
    for (GeomFieldDefn g : st.geomFields()) {
      SpatialReference from = o.sourceSrs() != null ? o.sourceSrs() : g.srs();
      SpatialReference to = o.targetSrs() != null ? o.targetSrs() : from;
      if (o.targetSrs() != null && from == null) {
        throw new JdalException(
            "Layer " + source.name() + " has no spatial reference; set a source SRS");
      }
      transforms.add(o.targetSrs() != null ? CoordinateTransformation.between(from, to) : null);
      GeomFieldDefn ng = g.withSrs(to);
      if (o.forceGeometryType() != null) ng = ng.withType(o.forceGeometryType(), g.dimension());
      geomFields.add(ng);
    }
    String name = single && o.newLayerName() != null ? o.newLayerName() : st.name();
    FeatureType dt = new FeatureType(name, st.fields(), geomFields, st.objects());
    if (!dst.driver().supportsObjects()) {
      try {
        dt = dt.flatten();
      } catch (IllegalArgumentException e) {
        throw new JdalException(e.getMessage(), e);
      }
    }

    if (o.append() && dst.layer(name).isPresent()) {
      return appendTo(dst.layer(name).get(), st, transforms, o);
    }
    return new LayerCopy(dst.createLayer(dt, o.layerOptions()), transforms, null);
  }

  /**
   * Features go into a layer that exists, field by field by name. A field that the layer lacks is
   * reported and left out; one that the source lacks stays empty.
   */
  private static LayerCopy appendTo(
      Layer existing, FeatureType source, List<CoordinateTransformation> transforms, TranslateOptions o) {
    FeatureType et = existing.type();
    int[] from = new int[et.fields().size()];
    var used = new java.util.HashSet<Integer>();
    for (int i = 0; i < from.length; i++) {
      from[i] = source.fieldIndex(et.fields().get(i).name()).orElse(-1);
      if (from[i] >= 0) used.add(from[i]);
    }
    for (int i = 0; i < source.fields().size(); i++) {
      if (!used.contains(i)) {
        Diagnostics.warn(
            "Field '"
                + source.fields().get(i).name()
                + "' of '"
                + source.name()
                + "' is not in layer '"
                + existing.name()
                + "': not copied");
      }
    }
    // coordinates go to the layer's reference system, if both are known and differ
    var moved = new ArrayList<CoordinateTransformation>();
    for (int i = 0; i < source.geomFields().size(); i++) {
      SpatialReference have = o.sourceSrs() != null ? o.sourceSrs() : source.geomFields().get(i).srs();
      SpatialReference want =
          o.targetSrs() != null
              ? o.targetSrs()
              : i < et.geomFields().size() ? et.geomFields().get(i).srs() : null;
      moved.add(
          have != null && want != null && !have.isSame(want)
              ? CoordinateTransformation.between(have, want)
              : null);
    }
    return new LayerCopy(existing, moved, from);
  }
}
