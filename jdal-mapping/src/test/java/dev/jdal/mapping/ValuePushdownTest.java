package dev.jdal.mapping;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.core.memory.MemoryDataset;
import dev.jdal.feature.*;
import dev.jdal.geom.GeometryType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Exact values reach the source of a mapped layer, by its names. */
class ValuePushdownTest {

  /** Records the queries it gets. */
  private static final class Spy implements Layer {
    final Layer layer;
    final List<Query> queries = new ArrayList<>();

    Spy(Layer layer) {
      this.layer = layer;
    }

    @Override
    public String name() {
      return layer.name();
    }

    @Override
    public FeatureType type() {
      return layer.type();
    }

    @Override
    public Set<Capability> capabilities() {
      return layer.capabilities();
    }

    @Override
    public Stream<Feature> features() {
      return layer.features();
    }

    @Override
    public Stream<Feature> features(Query query) {
      queries.add(query);
      return layer.features(query);
    }
  }

  private static Spy spy() {
    var ds = new MemoryDataset("memory");
    Layer l =
        ds.createLayer(
            FeatureType.of(
                "veg",
                GeometryType.NONE,
                null,
                List.of(
                    FieldDefn.of("vnavn", FieldType.STRING),
                    FieldDefn.of("ns", FieldType.STRING))),
            Map.of());
    for (String name : List.of("Storgata", "storgata")) {
      l.insert(Feature.builder(l.type()).set("vnavn", name).set("ns", "a").build());
    }
    return new Spy(l);
  }

  private static Layer mapped(Spy spy, String layer) {
    Dataset source =
        new Dataset() {
          @Override
          public String name() {
            return "spy";
          }

          @Override
          public Driver driver() {
            return null;
          }

          @Override
          public List<Layer> layers() {
            return List.of(spy);
          }
        };
    return Mapping.parse("{\"layers\": {\"veg\": " + layer + "}}").apply(source).layers().getFirst();
  }

  /** A query as the server makes it: the values, and a filter that ignores case. */
  private static Query asked(Map<String, String> values) {
    var filter = (ValueFilter) Query.ALL.withValues(values).filter();
    return Query.sql(filter.where()).withValues(values);
  }

  @Test
  void renamedFields() {
    Spy spy = spy();
    Layer layer = mapped(spy, "{\"name\": \"roads\", \"fields\": {\"vnavn\": \"name\"}}");
    try (var found = layer.features(asked(Map.of("name", "storgata")))) {
      assertEquals(1, found.count());
    }
    Query got = spy.queries.getLast();
    assertNull(got.where(), "the values say it all");
    var values = (ValueFilter) got.filter();
    assertEquals(Map.of("vnavn", Set.of("storgata")), values.values());
    assertNull(values.rest(), "so that the source can limit and count");
  }

  @Test
  void membersOfACollectedObject() {
    Spy spy = spy();
    Layer layer =
        mapped(spy, "{\"collect\": {\"id\": {\"from\": {\"navn\": \"vnavn\", \"rom\": \"ns\"}}}}");
    assertEquals(1, layer.count(asked(Map.of("id.navn", "Storgata"))));
    assertEquals(
        Map.of("vnavn", Set.of("Storgata")),
        ((ValueFilter) spy.queries.getLast().filter()).values());
  }
}
