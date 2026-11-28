package dev.jdal.server.oapif.jaxrs;

import dev.jdal.server.oapif.ApiRequest;
import dev.jdal.server.oapif.ApiResponse;
import dev.jdal.server.oapif.FeatureApi;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Encoded;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriInfo;
import java.io.InputStream;

/**
 * A {@link FeatureApi} in a Jakarta REST application. Extend it, give the subclass the path where
 * the API shall be, and say which API to use:
 *
 * <pre>
 * &#64;Path("/features")
 * public class MapFeatures extends FeatureApiResource {
 *   &#64;Inject FeatureApi api;
 *
 *   &#64;Override
 *   protected FeatureApi api() {
 *     return api;
 *   }
 * }
 * </pre>
 *
 * <p>Requests block while data is read. Cross-origin access, authentication and compression are the
 * application's, as for its other resources.
 */
public abstract class FeatureApiResource {

  protected abstract FeatureApi api();

  @GET
  public Response landingPage(@Context UriInfo uri) {
    return respond("GET", "", uri, null);
  }

  @HEAD
  public Response landingPageHead(@Context UriInfo uri) {
    return respond("HEAD", "", uri, null);
  }

  @GET
  @Path("{path: .*}")
  public Response resource(@Encoded @PathParam("path") String path, @Context UriInfo uri) {
    return respond("GET", path, uri, null);
  }

  @HEAD
  @Path("{path: .*}")
  public Response resourceHead(@Encoded @PathParam("path") String path, @Context UriInfo uri) {
    return respond("HEAD", path, uri, null);
  }

  @POST
  @Path("download")
  @Consumes(MediaType.WILDCARD)
  public Response download(InputStream body, @Context UriInfo uri) {
    return respond("POST", "download", uri, body);
  }

  private Response respond(String method, String path, UriInfo uri, InputStream body) {
    ApiResponse answer =
        api()
            .handle(
                new ApiRequest(
                    method,
                    path,
                    uri.getRequestUri().getRawQuery(),
                    base(uri.getAbsolutePath().toString(), path),
                    body));
    Response.ResponseBuilder response = Response.status(answer.status());
    answer.headers().forEach(response::header);
    if (method.equals("HEAD")) {
      answer.close();
      return response.build();
    }
    StreamingOutput entity =
        out -> {
          try (answer) {
            answer.writeTo(out);
          }
        };
    return response.entity(entity).build();
  }

  /** The URL of this resource: that of the request without the segments of {@code path}. */
  private static String base(String url, String path) {
    String base = url.replaceAll("/+$", "");
    for (String segment : path.split("/")) {
      if (!segment.isEmpty()) base = base.substring(0, base.lastIndexOf('/'));
    }
    return base;
  }
}
