package dev.jdal.cli;

import dev.jdal.core.Dataset;
import dev.jdal.core.Driver;
import dev.jdal.core.JdalException;
import dev.jdal.core.Jdal;
import dev.jdal.mapping.Schema;
import dev.jdal.vsi.Vsi;
import java.util.List;
import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

@CommandDefinition(
    name = "create",
    description =
        "Creates a dataset with empty layers from a schema file (types, required fields,"
            + " codelists, descriptions): create SCHEMA DST")
public class CreateCommand implements Command<CommandInvocation> {

  @Option(
      shortName = 'f',
      name = "format",
      description = "Output driver name (default: from extension)",
      completer = Converters.FormatCompleter.class,
      validator = Converters.FormatValidator.class)
  String format;

  @OptionList(
      name = "dsco",
      description = "Dataset creation option KEY=VALUE (repeatable)",
      converter = Converters.KeyValueConverter.class,
      completer = Converters.DatasetCreationCompleter.class)
  List<Converters.KeyValue> datasetOptions;

  @Arguments(description = "SCHEMA DST")
  List<String> args;

  @Override
  public CommandResult execute(CommandInvocation invocation) {
    if (args == null || args.size() != 2) {
      invocation.printErr("usage: jdal create [options] SCHEMA DST");
      return CommandResult.USAGE_ERROR;
    }
    try {
      Schema schema = Schema.read(args.get(0));
      String target = Vsi.expandHome(args.get(1));
      Driver driver =
          format != null && !format.isEmpty()
              ? Jdal.driver(format)
                  .orElseThrow(() -> new JdalException("Unknown driver " + format))
              : Jdal.driverForOutput(target)
                  .orElseThrow(() -> new JdalException("Cannot guess output format of " + target));
      if (!driver.canCreate()) {
        throw new JdalException("Driver " + driver.name() + " cannot create datasets");
      }
      var options = new java.util.LinkedHashMap<String, String>();
      if (datasetOptions != null) datasetOptions.forEach(kv -> options.put(kv.key(), kv.value()));
      try (Dataset dst = driver.create(target, options)) {
        schema.create(dst);
      }
      invocation.println(schema.layers().size() + " layers created");
      return CommandResult.SUCCESS;
    } catch (JdalException | IllegalArgumentException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    }
  }
}
