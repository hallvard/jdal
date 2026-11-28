package dev.jdal.cli;

import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.core.JdalException;
import dev.jdal.utils.Info;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

@CommandDefinition(
    name = "info",
    description = "Lists layers, or summarizes/dumps them (like ogrinfo)")
public class InfoCommand implements Command<CommandInvocation> {

  @Option(
      shortName = 's',
      name = "summary",
      hasValue = false,
      description = "Summary only: no feature listing")
  boolean summary;

  @Option(
      shortName = 'a',
      name = "all",
      hasValue = false,
      description = "Describe all layers with their features")
  boolean all;

  @Option(
      name = "mapping",
      description = "JSON file that renames layers and fields of the source, or selects fields",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String mapping;

  @OptionList(
      name = "oo",
      description = "Open option for the dataset KEY=VALUE (repeatable)",
      converter = Converters.KeyValueConverter.class)
  List<Converters.KeyValue> openOptions;

  @Argument(
      description = "Dataset",
      required = true,
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String dataset;

  @Override
  public CommandResult execute(CommandInvocation invocation) {
    Map<String, String> oo = new LinkedHashMap<>();
    if (openOptions != null) openOptions.forEach(kv -> oo.put(kv.key(), kv.value()));
    try (Dataset opened = Jdal.open(dataset, false, oo)) {
      Dataset ds = Mappings.view(mapping).apply(opened);
      invocation.print(Info.describe(ds, summary, all || summary));
      return CommandResult.SUCCESS;
    } catch (JdalException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    }
  }
}
