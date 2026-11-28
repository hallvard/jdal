package dev.jdal.driver.xlsx;

import dev.jdal.core.Capability;
import dev.jdal.core.Layer;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** A sheet, read when first asked about. Feature ids are the sheet's row numbers. */
final class SheetLayer implements Layer {

  private final Workbook workbook;
  private final String name;
  private final String path;
  private FeatureType type;
  private List<Feature> features;
  private boolean laidOut; // the sheet says something about its columns

  SheetLayer(Workbook workbook, String name, String path) {
    this.workbook = workbook;
    this.name = name;
    this.path = path;
  }

  private synchronized void read() {
    if (type != null) return;
    SheetReader r = new SheetReader(workbook, name, path);
    r.read();
    laidOut = r.laidOut();
    var table = workbook.geometry().apply(new GeometryColumns.Table(r.type(), r.features()));
    features = table.features();
    type = table.type();
  }

  /** An empty sheet that nothing seems to have been done with. */
  boolean isUnused() {
    read();
    return !laidOut && features.isEmpty();
  }

  @Override
  public String name() {
    return name;
  }

  @Override
  public FeatureType type() {
    read();
    return type;
  }

  @Override
  public Set<Capability> capabilities() {
    return EnumSet.of(Capability.RANDOM_READ, Capability.FAST_FEATURE_COUNT);
  }

  @Override
  public Stream<Feature> features() {
    read();
    return features.stream();
  }

  @Override
  public long count() {
    read();
    return features.size();
  }

  @Override
  public Optional<Feature> feature(long fid) {
    read();
    if (features.isEmpty()) return Optional.empty();
    long i = fid - features.getFirst().fid();
    return i >= 0 && i < features.size() ? Optional.of(features.get((int) i)) : Optional.empty();
  }
}
