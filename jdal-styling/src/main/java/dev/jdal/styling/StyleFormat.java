package dev.jdal.styling;

import dev.jdal.core.JdalException;
import java.util.List;

/**
 * A style format, found with {@link java.util.ServiceLoader}. A format may only read or only
 * write.
 */
public interface StyleFormat {

  /** For instance {@code sld}. */
  String name();

  List<String> mediaTypes();

  /** Whether {@code data} looks like this format. */
  default boolean identify(byte[] data, String path) {
    return false;
  }

  /**
   * @param path where {@code data} came from, to resolve relative references; may be null
   */
  default Converted<StyleSheet> read(byte[] data, String path) {
    throw new JdalException("Reading " + name() + " styles is not supported");
  }

  /**
   * For formats that give scale limits as zoom levels, whose scale depends on where one looks.
   *
   * @param latitude where maps are looked at
   */
  default Converted<StyleSheet> read(byte[] data, String path, double latitude) {
    return read(data, path);
  }

  default Converted<byte[]> write(StyleSheet style, WriteOptions options) {
    throw new JdalException("Writing " + name() + " styles is not supported");
  }
}
