package dev.jdal.cli;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.aesh.AeshRuntimeRunner;
import org.aesh.command.CommandResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillCommandTest {

  @TempDir Path dir;

  @Test
  void theBundledGuideIsTheSkillOfTheRepository() throws Exception {
    String bundled = SkillCommand.text();
    assertTrue(bundled.startsWith("---\nname: jdal\n"));
    assertTrue(bundled.contains("## 2. Java API"));
    Path source = Path.of("..", ".claude", "skills", "jdal", "SKILL.md");
    if (Files.exists(source)) assertEquals(Files.readString(source), bundled);
  }

  @Test
  void installingWritesAndReplacesTheFile() throws Exception {
    String path = SkillCommand.install(dir.resolve(".claude/skills").toString());
    assertEquals(dir.resolve(".claude/skills/jdal/SKILL.md").toString(), path);
    assertEquals(SkillCommand.text(), Files.readString(Path.of(path)));
    Files.writeString(Path.of(path), "old");
    SkillCommand.install(dir.resolve(".claude/skills").toString());
    assertEquals(SkillCommand.text(), Files.readString(Path.of(path)));
  }

  @Test
  void theCommandInstallsToTheGivenDirectoryAndTheHomeByDefault() throws Exception {
    CommandResult r =
        AeshRuntimeRunner.builder()
            .command(JdalCommand.class)
            .args(new String[] {"skill", "--dir", dir.resolve("agents").toString()})
            .execute();
    assertEquals(CommandResult.SUCCESS.getExitCode(), r.getExitCode());
    assertTrue(Files.exists(dir.resolve("agents/jdal/SKILL.md")));

    String savedHome = System.getProperty("user.home");
    System.setProperty("user.home", dir.resolve("home").toString());
    try {
      r =
          AeshRuntimeRunner.builder()
              .command(JdalCommand.class)
              .args(new String[] {"skill", "--install"})
              .execute();
      assertEquals(CommandResult.SUCCESS.getExitCode(), r.getExitCode());
      assertTrue(Files.exists(dir.resolve("home/.claude/skills/jdal/SKILL.md")));
    } finally {
      System.setProperty("user.home", savedHome);
    }
  }
}
