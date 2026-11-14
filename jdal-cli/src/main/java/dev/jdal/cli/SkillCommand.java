package dev.jdal.cli;

import dev.jdal.core.JdalException;
import dev.jdal.vsi.Vsi;
import dev.jdal.vsi.VsiPath;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Option;

/**
 * The usage guide of jdal as an agent skill ({@code SKILL.md}), bundled in the jar: printed, or
 * installed where coding agents look for skills.
 */
@CommandDefinition(
    name = "skill",
    description = "Prints the jdal usage guide (an agent skill), or installs it for coding agents")
public class SkillCommand implements Command<CommandInvocation> {

  static final String RESOURCE = "/dev/jdal/cli/SKILL.md";
  static final String DEFAULT_DIRECTORY = "~/.claude/skills";

  @Option(
      name = "install",
      hasValue = false,
      description =
          "Write the guide to DIR/jdal/SKILL.md (DIR is ~/.claude/skills unless --dir is given)")
  boolean install;

  @Option(
      name = "dir",
      description =
          "Skills directory to install into, e.g. .claude/skills for one project (implies"
              + " --install)")
  String dir;

  @Override
  public CommandResult execute(CommandInvocation invocation) {
    try {
      if (!install && dir == null) {
        invocation.print(text());
        return CommandResult.SUCCESS;
      }
      String target = install(dir == null ? DEFAULT_DIRECTORY : dir);
      invocation.println(target);
      return CommandResult.SUCCESS;
    } catch (JdalException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    }
  }

  /** The text of the skill, as bundled. */
  static String text() {
    try (InputStream in = SkillCommand.class.getResourceAsStream(RESOURCE)) {
      if (in == null) throw new JdalException("The jar contains no usage guide");
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new JdalException("Cannot read the usage guide: " + e.getMessage(), e);
    }
  }

  /** Writes {@code directory/jdal/SKILL.md} (replacing an older copy) and returns its path. */
  static String install(String directory) {
    String target = VsiPath.join(VsiPath.join(Vsi.expandHome(directory), "jdal"), "SKILL.md");
    try {
      Vsi.global().mkdirs(VsiPath.parent(target));
      Vsi.global().writeString(target, text());
    } catch (IOException e) {
      throw new JdalException("Cannot write " + target + ": " + e.getMessage(), e);
    }
    return target;
  }
}
