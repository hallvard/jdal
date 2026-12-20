package dev.jdal.driver.xlsx;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.Driver;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.core.Options;
import dev.jdal.feature.FeatureType;
import dev.jdal.vsi.Vsi;
import dev.jdal.vsi.VsiMode;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A workbook being created: one sheet per layer. A sheet is written to a file of its own beside the
 * workbook while features arrive, and the workbook (a zip of XML parts) is put together when the
 * dataset is closed, so that no sheet has to fit in memory.
 */
final class XlsxWriteDataset implements Dataset {

  private static final Vsi VSI = Vsi.global();
  /** Excel's limits on a sheet's name. */
  private static final int MAX_SHEET_NAME = 31;

  private final XlsxDriver driver;
  private final String location;
  private final String path;
  private final List<XlsxWriteLayer> layers = new ArrayList<>();
  private boolean closed;

  XlsxWriteDataset(XlsxDriver driver, String location, String path) {
    this.driver = driver;
    this.location = location;
    this.path = path;
  }

  @Override
  public String name() {
    return location;
  }

  @Override
  public Driver driver() {
    return driver;
  }

  @Override
  public synchronized List<Layer> layers() {
    return List.copyOf(layers);
  }

  @Override
  public boolean canCreateLayers() {
    return !closed;
  }

  @Override
  public synchronized Layer createLayer(FeatureType type, Map<String, String> options) {
    if (closed) throw new JdalException("The workbook is closed");
    if (layer(type.name()).isPresent()) {
      throw new JdalException("Layer " + type.name() + " already exists");
    }
    String sheet = sheetName(type.name());
    String tmp = path + "." + (layers.size() + 1) + ".sheet.tmp";
    XlsxWriteLayer l = new XlsxWriteLayer(type.withName(sheet), tmp, Options.of(options));
    layers.add(l);
    return l;
  }

  /** The name a sheet can have: no more than 31 characters, none of {@code []:*?/\}, not taken. */
  private String sheetName(String wanted) {
    String name = wanted.replaceAll("[\\[\\]:*?/\\\\]", "_");
    if (name.startsWith("'") || name.endsWith("'")) name = name.replace('\'', '_');
    if (name.length() > MAX_SHEET_NAME) name = name.substring(0, MAX_SHEET_NAME);
    if (name.isBlank()) name = "Sheet" + (layers.size() + 1);
    String candidate = name;
    for (int n = 2; taken(candidate); n++) {
      String suffix = "_" + n;
      candidate =
          name.substring(0, Math.min(name.length(), MAX_SHEET_NAME - suffix.length())) + suffix;
    }
    if (!candidate.equals(wanted)) {
      Diagnostics.warn("Layer " + wanted + " is a sheet called " + candidate + " in " + location);
    }
    return candidate;
  }

  private boolean taken(String name) {
    return layers.stream().anyMatch(l -> l.name().equalsIgnoreCase(name));
  }

  @Override
  public synchronized void close() {
    if (closed) return;
    closed = true;
    try {
      for (XlsxWriteLayer l : layers) l.close();
      if (layers.isEmpty()) {
        // a workbook needs a sheet
        layers.add(new XlsxWriteLayer(FeatureType.of("Sheet1", List.of()), path + ".1.sheet.tmp", Options.of(Map.of())));
        layers.getFirst().close();
      }
      assemble();
    } catch (IOException e) {
      throw new JdalException("Cannot write " + location + ": " + e.getMessage(), e);
    } finally {
      for (XlsxWriteLayer l : layers) {
        try {
          VSI.deleteIfExists(l.file());
        } catch (IOException ignored) {
          // a temporary file; it is only in the way
        }
      }
    }
  }

  private void assemble() throws IOException {
    VSI.mkdirs(dev.jdal.vsi.VsiPath.parent(path));
    try (OutputStream file = VSI.newOutputStream(path, VsiMode.WRITE);
        ZipOutputStream zip = new ZipOutputStream(file)) {
      part(zip, "[Content_Types].xml", contentTypes());
      part(zip, "_rels/.rels", XlsxXml.ROOT_RELS);
      part(zip, "xl/workbook.xml", workbook());
      part(zip, "xl/_rels/workbook.xml.rels", workbookRels());
      part(zip, "xl/styles.xml", XlsxXml.STYLES);
      for (int i = 0; i < layers.size(); i++) {
        zip.putNextEntry(new ZipEntry("xl/worksheets/sheet" + (i + 1) + ".xml"));
        try (InputStream in = VSI.newInputStream(layers.get(i).file())) {
          in.transferTo(zip);
        }
        zip.closeEntry();
      }
    }
  }

  private static void part(ZipOutputStream zip, String name, String xml) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(xml.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }

  private String contentTypes() {
    StringBuilder b = new StringBuilder(XlsxXml.DECLARATION);
    b.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">");
    b.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>");
    b.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>");
    b.append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>");
    b.append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>");
    for (int i = 1; i <= layers.size(); i++) {
      b.append("<Override PartName=\"/xl/worksheets/sheet").append(i)
          .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
    }
    return b.append("</Types>").toString();
  }

  private String workbook() {
    StringBuilder b = new StringBuilder(XlsxXml.DECLARATION);
    b.append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
        .append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>");
    for (int i = 0; i < layers.size(); i++) {
      b.append(String.format(Locale.ROOT, "<sheet name=\"%s\" sheetId=\"%d\" r:id=\"rId%d\"/>",
          XlsxXml.escape(layers.get(i).name()), i + 1, i + 1));
    }
    return b.append("</sheets></workbook>").toString();
  }

  private String workbookRels() {
    StringBuilder b = new StringBuilder(XlsxXml.DECLARATION);
    b.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
    for (int i = 1; i <= layers.size(); i++) {
      b.append("<Relationship Id=\"rId").append(i)
          .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet")
          .append(i).append(".xml\"/>");
    }
    b.append("<Relationship Id=\"rId").append(layers.size() + 1)
        .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>");
    return b.append("</Relationships>").toString();
  }
}
