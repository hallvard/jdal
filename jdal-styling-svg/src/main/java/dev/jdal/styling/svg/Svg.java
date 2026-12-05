package dev.jdal.styling.svg;

import java.util.Locale;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.StringWriter;

/** A little writer of SVG elements. */
final class Svg {

  private final StringWriter text = new StringWriter();
  private final XMLStreamWriter xml;

  Svg() {
    try {
      xml = XMLOutputFactory.newInstance().createXMLStreamWriter(text);
    } catch (XMLStreamException e) {
      throw new IllegalStateException(e);
    }
  }

  static String number(double d) {
    if (d == Math.rint(d) && Math.abs(d) < 1e15) return Long.toString((long) d);
    String s = String.format(Locale.ROOT, "%.3f", d);
    return s.replaceAll("0+$", "").replaceAll("\\.$", "");
  }

  private void element(String name, boolean empty, Object[] attributes) {
    try {
      if (empty) xml.writeEmptyElement(name);
      else xml.writeStartElement(name);
      for (int i = 0; i < attributes.length; i += 2) {
        Object value = attributes[i + 1];
        if (value == null) continue;
        xml.writeAttribute(
            (String) attributes[i],
            value instanceof Number n ? number(n.doubleValue()) : legal(value.toString()));
      }
    } catch (XMLStreamException e) {
      throw new IllegalStateException(e);
    }
  }

  /** An element without content; null attributes are left out. */
  void empty(String name, Object... attributes) {
    element(name, true, attributes);
  }

  void start(String name, Object... attributes) {
    element(name, false, attributes);
  }

  void end() {
    try {
      xml.writeEndElement();
    } catch (XMLStreamException e) {
      throw new IllegalStateException(e);
    }
  }

  void text(String content) {
    try {
      xml.writeCharacters(legal(content));
    } catch (XMLStreamException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Without the characters XML cannot carry, which data may well have. */
  private static String legal(String s) {
    return s.codePoints()
        .filter(
            c ->
                c == '\t' || c == '\n' || c == '\r' || c >= 0x20 && c <= 0xd7ff
                    || c >= 0xe000 && c <= 0xfffd || c >= 0x10000)
        .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
        .toString();
  }

  /** Puts in what another writer has written. */
  void raw(String fragment) {
    try {
      // closes a start tag that is still open
      xml.writeCharacters("");
      xml.flush();
    } catch (XMLStreamException e) {
      throw new IllegalStateException(e);
    }
    text.write(fragment);
  }

  @Override
  public String toString() {
    try {
      xml.flush();
    } catch (XMLStreamException e) {
      throw new IllegalStateException(e);
    }
    return text.toString();
  }
}
