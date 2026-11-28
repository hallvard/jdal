package dev.jdal.mapping;

import dev.jdal.core.Dataset;
import dev.jdal.core.Driver;
import dev.jdal.core.Layer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/** A dataset seen through a mapping. SQL runs with the generic engine, on the mapped names. */
final class MappedDataset implements Dataset {

  private final Dataset source;
  private final List<Layer> layers;

  MappedDataset(Dataset source, Mapping mapping) {
    this.source = source;
    for (String name : mapping.layers().keySet()) {
      if (source.layers().stream().noneMatch(l -> l.name().equalsIgnoreCase(name))) {
        throw Mapping.error("no layer '" + name + "' in " + source.name());
      }
    }
    List<Layer> out = new ArrayList<>();
    var names = new HashSet<String>();
    for (Layer layer : source.layers()) {
      var mapped = new MappedLayer(layer, mapping, mapping.layers().get(layer.name()));
      if (!names.add(mapped.name().toLowerCase(Locale.ROOT))) {
        throw Mapping.error("two layers would be called '" + mapped.name() + "'");
      }
      out.add(mapped);
    }
    this.layers = List.copyOf(out);
  }

  @Override
  public String name() {
    return source.name();
  }

  @Override
  public Driver driver() {
    return source.driver();
  }

  @Override
  public List<Layer> layers() {
    return layers;
  }

  @Override
  public boolean isUsable() {
    return source.isUsable();
  }

  @Override
  public void close() {
    source.close();
  }
}
