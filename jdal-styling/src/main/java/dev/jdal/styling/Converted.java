package dev.jdal.styling;

import java.util.List;

/**
 * The result of a conversion, with what was dropped or approximated on the way. Nothing is lost
 * without a note.
 */
public record Converted<T>(T value, List<String> notes) {

  public Converted {
    notes = List.copyOf(notes);
  }
}
