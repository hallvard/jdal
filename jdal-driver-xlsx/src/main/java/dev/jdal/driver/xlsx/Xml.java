package dev.jdal.driver.xlsx;

import dev.jdal.core.JdalException;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.io.InputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Streaming through the XML parts of a workbook. Elements are known by their local names. */
final class Xml {

  private Xml() {}

  /** What is done with the parts of a document. */
  interface Handler {
    default void start(String name, XMLStreamReader attributes) {}

    default void end(String name) {}

    default void text(String text) {}
  }

  /** No DTDs and nothing from outside the document: the file may come from anyone. */
  private static XMLInputFactory factory() {
    XMLInputFactory f = XMLInputFactory.newFactory();
    f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    return f;
  }

  /**
   * Parses a part.
   *
   * @return false if the workbook does not have it
   */
  static boolean parse(String path, Handler handler) {
    if (!Vsi.global().exists(path)) return false;
    try (InputStream in = Vsi.global().newInputStream(path)) {
      XMLStreamReader r = factory().createXMLStreamReader(in);
      try {
        while (r.hasNext()) {
          switch (r.next()) {
            case XMLStreamConstants.START_ELEMENT -> handler.start(r.getLocalName(), r);
            case XMLStreamConstants.END_ELEMENT -> handler.end(r.getLocalName());
            case XMLStreamConstants.CHARACTERS,
                    XMLStreamConstants.CDATA,
                    XMLStreamConstants.SPACE ->
                handler.text(r.getText());
            default -> {}
          }
        }
      } finally {
        r.close();
      }
      return true;
    } catch (IOException | XMLStreamException e) {
      throw new JdalException("XML parsing of " + path + " failed: " + e.getMessage(), e);
    }
  }

  /** The attribute without a namespace prefix, or {@code fallback}. */
  static String attribute(XMLStreamReader r, String name, String fallback) {
    for (int i = 0; i < r.getAttributeCount(); i++) {
      String prefix = r.getAttributePrefix(i);
      if ((prefix == null || prefix.isEmpty()) && r.getAttributeLocalName(i).equals(name)) {
        return r.getAttributeValue(i);
      }
    }
    return fallback;
  }

  /** The attribute {@code prefix:name} with any prefix, such as the relationship id of a sheet. */
  static String qualifiedAttribute(XMLStreamReader r, String name) {
    for (int i = 0; i < r.getAttributeCount(); i++) {
      String prefix = r.getAttributePrefix(i);
      if (prefix != null && !prefix.isEmpty() && r.getAttributeLocalName(i).equals(name)) {
        return r.getAttributeValue(i);
      }
    }
    return null;
  }

  /** A number attribute as C's atoi reads it, or {@code fallback} if it is missing. */
  static int number(XMLStreamReader r, String name, int fallback) {
    String v = attribute(r, name, null);
    if (v == null) return fallback;
    try {
      return Integer.parseInt(v.strip());
    } catch (NumberFormatException e) {
      return 0;
    }
  }
}
