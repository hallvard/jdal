package dev.jdal.server.oapif;

import dev.jdal.json.Json;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The answer to an {@link ApiRequest}. A download is a temporary file, so the response must be
 * closed after it has been written, or when it will not be.
 */
public final class ApiResponse implements AutoCloseable {

  private final Response response;
  private final Map<String, String> headers = new LinkedHashMap<>();
  private final byte[] bytes; // null if the body is a file
  private final long length;

  ApiResponse(Response response, Map<String, String> extra) {
    this.response = response;
    headers.put("Content-Type", response.contentType());
    if (response.crs() != null) headers.put("Content-Crs", "<" + response.crs() + ">");
    if (response.bytes() != null) {
      bytes = response.bytes();
      length = bytes.length;
    } else if (response.file() == null) {
      bytes = Json.write(response.body()).getBytes(StandardCharsets.UTF_8);
      length = bytes.length;
    } else {
      bytes = null;
      headers.put(
          "Content-Disposition",
          "attachment; filename=\"" + response.file().getFileName() + "\"");
      try {
        length = Files.size(response.file());
      } catch (IOException e) {
        close();
        throw new java.io.UncheckedIOException(e);
      }
    }
    headers.putAll(extra);
  }

  public int status() {
    return response.status();
  }

  /** Content-Type and whatever else the response needs. */
  public Map<String, String> headers() {
    return Collections.unmodifiableMap(headers);
  }

  /** The number of bytes that {@link #writeTo} writes. */
  public long length() {
    return length;
  }

  /** Writes the body, once. */
  public void writeTo(OutputStream out) throws IOException {
    if (bytes != null) out.write(bytes);
    else Files.copy(response.file(), out);
  }

  /** Removes the temporary file, if there is one. */
  @Override
  public void close() {
    if (response.file() != null) Download.delete(response.file());
  }
}
