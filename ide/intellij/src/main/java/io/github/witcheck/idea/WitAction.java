package io.github.witcheck.idea;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;

public class WitAction extends AnAction {
  public static final class Inspect extends WitAction {
    public Inspect() { super("inspect"); }
  }

  public static final class Compare extends WitAction {
    public Compare() { super("compare"); }
  }

  public static final class History extends WitAction {
    public History() { super("history"); }
  }

  public static final class Generate extends WitAction {
    public Generate() { super("generate"); }
  }

  private final String mode;

  WitAction(String mode) { this.mode = mode; }

  @Override
  public void actionPerformed(@NotNull AnActionEvent event) {
    Project project = event.getProject();
    if (project == null || project.getBasePath() == null) return;
    Path repo = Path.of(project.getBasePath());
    var settings = PropertiesComponent.getInstance();
    String jar = Messages.showInputDialog(project, "Absolute path to the WITCheck CLI JAR",
        "WITCheck", null, settings.getValue("witcheck.cliJar", ""), null);
    if (jar == null || jar.isBlank()) return;
    if (!Path.of(jar).isAbsolute() || !Files.isRegularFile(Path.of(jar))) {
      Messages.showErrorDialog(project, "Choose an existing CLI JAR.", "WITCheck");
      return;
    }
    settings.setValue("witcheck.cliJar", jar);
    String javaHome = System.getenv("JAVA_HOME");
    String java = javaHome == null ? "java" : Path.of(javaHome, "bin", "java").toString();
    var args = new ArrayList<>(List.of(java, "-jar", jar, "--repo", repo.toString()));
    String report = "expaths.html";
    if (mode.equals("inspect")) {
      args.addAll(List.of("--scope", "project", "--dry-run"));
    } else if (mode.equals("generate")) {
      int selection = Messages.showChooseDialog(project, "Select the WIT paths for generation. "
          + "Selected source can be sent to the configured provider.", "WITCheck",
          null, new String[]{"uncovered", "all"}, "uncovered");
      if (selection < 0) return;
      args.addAll(List.of("--scope", "project", "--selection", selection == 0 ? "uncovered" : "all"));
    } else {
      String base = Messages.showInputDialog(project, "Base commit or reference", "WITCheck", null, "HEAD^", null);
      if (base == null || base.isBlank()) return;
      String head = Messages.showInputDialog(project, "Head commit or reference", "WITCheck", null, "HEAD", null);
      if (head == null || head.isBlank()) return;
      args.addAll(List.of("--scope", "diff", "--base", base, "--head", head, "--dry-run"));
      if (mode.equals("history")) {
        args.add("--history");
        report = "history.html";
      }
    }
    Path policy = repo.resolve(".witcheck.yml");
    if (Files.isRegularFile(policy)) args.addAll(List.of("--config", policy.toString()));
    else if (mode.equals("generate")) {
      Messages.showErrorDialog(project, "Generation requires .witcheck.yml.", "WITCheck");
      return;
    }
    if (Messages.showOkCancelDialog(project,
        "Run WITCheck on the committed Java sources under " + repo + "? The project policy is applied.",
        "WITCheck", Messages.getQuestionIcon()) != Messages.OK) return;
    launch(project, repo, args, report);
  }

  private static void launch(Project project, Path repo, List<String> args, String report) {
    new Task.Backgroundable(project, "WITCheck", true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        Process process = null;
        Path log = null;
        try {
          Path folder = Files.createTempDirectory("witcheck-idea-");
          Path out = folder.resolve("report");
          log = folder.resolve("witcheck.log");
          args.addAll(List.of("--out", out.toString()));
          process = new ProcessBuilder(args).directory(repo.toFile())
              .redirectErrorStream(true).redirectOutput(log.toFile()).start();
          while (!process.waitFor(300, TimeUnit.MILLISECONDS)) indicator.checkCanceled();
          Path file = out.resolve(report);
          if (!Files.isRegularFile(file)) throw new IllegalStateException("Report unavailable.");
          ApplicationManager.getApplication().invokeLater(() -> BrowserUtil.browse(file.toUri()));
        } catch (com.intellij.openapi.progress.ProcessCanceledException e) {
          if (process != null) process.destroy();
          throw e;
        } catch (Exception e) {
          String message = e.getMessage() + (log == null ? "" : "\nLog: " + log);
          ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) Messages.showErrorDialog(project, message, "WITCheck");
          });
        }
      }
    }.queue();
  }
}
