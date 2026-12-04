package dev.jdal.cli;

import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.core.JdalException;
import dev.jdal.server.oapif.ApiConfig;
import dev.jdal.server.oapif.FeatureServer;
import dev.jdal.server.oapif.ServerOptions;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

@CommandDefinition(
    name = "serve",
    description =
        "Serves a dataset as OGC API - Features (read only): serve SRC [layers...], or serve"
            + " --config FILE")
public class ServeCommand implements Command<CommandInvocation> {

  @Option(shortName = 'p', name = "port", description = "Port (default 8080)")
  Integer port;

  @Option(name = "host", description = "Address to listen on (default 127.0.0.1)")
  String host;

  @Option(name = "base-url", description = "Public URL used in links, e.g. behind a proxy")
  String baseUrl;

  @Option(
      name = "cors",
      hasValue = false,
      description = "Let web pages from any origin read the data")
  boolean cors;

  @Option(name = "title", description = "Title of the service")
  String title;

  @Option(
      name = "a_srs",
      description = "CRS of the data, when it has none or the wrong one",
      converter = Converters.SrsConverter.class)
  SpatialReference sourceSrs;

  @OptionList(
      name = "crs",
      description = "Also offer this CRS to clients, e.g. EPSG:25833 (repeatable)",
      converter = Converters.SrsConverter.class)
  List<SpatialReference> crs;

  @Option(
      name = "download-limit",
      description = "Most features in a download (default and -1: any number; 0: no downloads)")
  Long downloadLimit;

  @Option(
      name = "area-simplification",
      description =
          "Simplify the area of a download for the query: below 1 the fraction of vertices kept,"
              + " above 1 the number aimed at (default, 0 and 1: not)")
  Double areaSimplification;

  @Option(
      name = "connections",
      description = "Datasets (database connections) open at once (default 8)")
  Integer connections;

  @OptionList(
      name = "oo",
      description = "Open option for the source KEY=VALUE (repeatable)",
      converter = Converters.KeyValueConverter.class)
  List<Converters.KeyValue> openOptions;

  @Option(
      name = "mapping",
      description = "JSON file that renames layers and fields of the source, or selects fields",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String mapping;

  @Option(
      name = "config",
      description = "JSON file that describes the API and the sources of its layers",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String config;

  @Arguments(
      description = "SRC [layers...]",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  List<String> args;

  @Override
  public CommandResult execute(CommandInvocation invocation) {
    boolean noSource = args == null || args.isEmpty();
    if (config == null && noSource) {
      invocation.printErr("usage: jdal serve [options] SRC [layer...] | --config FILE");
      return CommandResult.USAGE_ERROR;
    }
    if (config != null
        && (!noSource || openOptions != null || mapping != null || sourceSrs != null)) {
      invocation.printErr(
          "ERROR: with --config, the file names the sources: no SRC, --oo, --mapping or --a_srs");
      return CommandResult.USAGE_ERROR;
    }
    Map<String, String> oo = new LinkedHashMap<>();
    if (openOptions != null) openOptions.forEach(kv -> oo.put(kv.key(), kv.value()));
    ApiConfig api = null;
    ServerOptions options;
    try {
      if (config != null) api = ApiConfig.read(config);
      options = api == null ? ServerOptions.defaults() : api.options();
      // what the command line says wins over the configuration
      if (crs != null) options = options.withCrs(crs);
    } catch (JdalException | IllegalArgumentException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    }
    if (baseUrl != null) options = options.withBaseUrl(baseUrl);
    options = options.withCors(cors).withSourceSrs(sourceSrs);
    if (api == null) options = options.withLayers(args.subList(1, args.size()));
    if (port != null) options = options.withPort(port);
    if (host != null) options = options.withHost(host);
    if (title != null) options = options.withTitle(title);
    if (downloadLimit != null) {
      if (downloadLimit < ServerOptions.UNLIMITED) {
        invocation.printErr("ERROR: --download-limit cannot be below -1");
        return CommandResult.FAILURE;
      }
      options = options.withDownloadLimit(downloadLimit);
    }
    if (areaSimplification != null) {
      if (!(areaSimplification >= 0) || areaSimplification.isInfinite()) {
        invocation.printErr("ERROR: --area-simplification cannot be negative");
        return CommandResult.FAILURE;
      }
      options = options.withAreaSimplification(areaSimplification);
    }
    if (connections != null) {
      if (connections < 1) {
        invocation.printErr("ERROR: --connections must be at least 1");
        return CommandResult.FAILURE;
      }
      options = options.withConnections(connections);
    }
    Supplier<Dataset> datasets = api != null ? api.sources().opener() : datasets(oo);
    try (FeatureServer server = FeatureServer.start(datasets, options)) {
      invocation.println(
          "Serving "
              + String.join(", ", server.collections())
              + " at "
              + server.uri()
              + " (Ctrl-C stops)");
      Thread.currentThread().join();
      return CommandResult.SUCCESS;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return CommandResult.SUCCESS;
    } catch (IOException e) {
      invocation.printErr("ERROR: Cannot start the server: " + e.getMessage());
      return CommandResult.FAILURE;
    } catch (JdalException | IllegalArgumentException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    }
  }

  /** Opens SRC as the options and the mapping file say. */
  private Supplier<Dataset> datasets(Map<String, String> oo) {
    String source = args.getFirst();
    var view = Mappings.view(mapping);
    return () -> {
      Dataset opened = Jdal.open(source, false, oo);
      try {
        return view.apply(opened);
      } catch (RuntimeException e) {
        opened.close();
        throw e;
      }
    };
  }
}
