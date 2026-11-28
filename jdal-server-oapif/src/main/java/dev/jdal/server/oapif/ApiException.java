package dev.jdal.server.oapif;

/** A request that is answered with an error status and a message for the client. */
final class ApiException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  final int status;
  final String code;

  ApiException(int status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  static ApiException badParameter(String message) {
    return new ApiException(400, "InvalidParameterValue", message);
  }

  static ApiException notFound(String message) {
    return new ApiException(404, "NotFound", message);
  }
}
