package dev.jdal.cli;

import dev.jdal.core.JdalException;
import dev.jdal.geoforge.GeoForge;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;

/** {@code jdal geoforge TEMPLATE}: the configuration of a service, from a GeoForge model. */
@CommandDefinition(
    name = "geoforge",
    description =
        "Writes the configuration of a service (for serve --config) from a GeoForge model:"
            + " geoforge TEMPLATE [--model FILE] [--output FILE]")
public class GeoForgeCommand implements Command<CommandInvocation> {

  @Option(
      name = "model",
      description = "The compiled model (.geoforge.json), if the template does not name it",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String model;

  @Option(
      shortName = 'o',
      name = "output",
      description = "Write the configuration to this file instead of printing it",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String output;

  @Argument(
      description = "TEMPLATE: a configuration with one source, and the model",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String template;

  @Override
  public CommandResult execute(CommandInvocation invocation) {
    if (template == null) {
      invocation.printErr("usage: jdal geoforge TEMPLATE [--model FILE] [--output FILE]");
      return CommandResult.USAGE_ERROR;
    }
    try {
      GeoForge.Result result =
          GeoForge.translate(Path.of(template), model == null ? null : Path.of(model));
      for (String note : result.notes()) invocation.printErr("NOTE: " + note);
      if (output == null) {
        invocation.print(result.config());
      } else {
        Files.writeString(Path.of(output), result.config(), StandardCharsets.UTF_8);
      }
      return CommandResult.SUCCESS;
    } catch (JdalException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    } catch (IOException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    }
  }
}
