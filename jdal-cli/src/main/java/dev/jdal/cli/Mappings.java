package dev.jdal.cli;

import dev.jdal.core.Dataset;
import dev.jdal.mapping.Mapping;
import java.util.function.UnaryOperator;

/** The {@code --mapping} option of the commands. */
final class Mappings {

  private Mappings() {}

  /** The source as the mapping file shows it; the source itself without a file. */
  static UnaryOperator<Dataset> view(String file) {
    if (file == null) return UnaryOperator.identity();
    var holder = new Mapping[1];
    return source -> {
      synchronized (holder) {
        if (holder[0] == null) holder[0] = Mapping.read(file);
      }
      return holder[0].apply(source);
    };
  }
}
