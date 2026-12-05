package dev.jdal.styling;

import dev.jdal.core.JdalException;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.util.List;
import java.util.ServiceLoader;

/** Entry points to the installed style formats. */
public final class Styles {

  private Styles() {}

  public static List<StyleFormat> formats() {
    return ServiceLoader.load(StyleFormat.class).stream().map(ServiceLoader.Provider::get).toList();
  }

  public static StyleFormat format(String name) {
    return formats().stream()
        .filter(f -> f.name().equalsIgnoreCase(name))
        .findFirst()
        .orElseThrow(() -> new JdalException("Unknown style format: " + name));
  }

  /** Reads a style file of any installed format, through the virtual file system. */
  public static Converted<StyleSheet> read(String path) {
    return read(path, 0);
  }

  /**
   * @param latitude where maps are looked at, as in {@link StyleFormat#read(byte[], String,
   *     double)}
   */
  public static Converted<StyleSheet> read(String path, double latitude) {
    byte[] data;
    try {
      data = Vsi.global().readAllBytes(path);
    } catch (java.nio.file.NoSuchFileException e) {
      throw new JdalException(path + ": No such file or directory");
    } catch (IOException e) {
      throw new JdalException("Cannot read " + path + ": " + e.getMessage());
    }
    return formats().stream()
        .filter(f -> f.identify(data, path))
        .findFirst()
        .orElseThrow(() -> new JdalException(path + ": not recognised as a style"))
        .read(data, path, latitude);
  }
}
