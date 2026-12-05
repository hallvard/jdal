package dev.jdal.styling.sld;

import dev.jdal.styling.Converted;
import dev.jdal.styling.StyleFormat;
import dev.jdal.styling.StyleSheet;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** OGC Styled Layer Descriptor 1.0 and Symbology Encoding 1.1. Reading only, so far. */
public final class SldFormat implements StyleFormat {

  @Override
  public String name() {
    return "sld";
  }

  @Override
  public List<String> mediaTypes() {
    return List.of("application/vnd.ogc.sld+xml", "application/vnd.ogc.se+xml");
  }

  @Override
  public boolean identify(byte[] data, String path) {
    String head =
        new String(data, 0, Math.min(data.length, 4096), StandardCharsets.ISO_8859_1);
    return head.contains("<")
        && (head.contains("StyledLayerDescriptor")
            || head.contains("FeatureTypeStyle")
            || head.contains("UserStyle"));
  }

  @Override
  public Converted<StyleSheet> read(byte[] data, String path) {
    return new SldReader(path).read(data);
  }
}
