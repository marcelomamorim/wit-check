package io.github.witcheck.idea;

import com.intellij.ide.BrowserUtil;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

public class WitAction extends AnAction {
  public static final class Inspect extends WitAction { public Inspect() { super("inspect"); } }
  public static final class Compare extends WitAction { public Compare() { super("compare"); } }
  public static final class History extends WitAction { public History() { super("history"); } }
  public static final class PullRequest extends WitAction { public PullRequest() { super("pr"); } }
  public static final class Configure extends WitAction { public Configure() { super("configure"); } }
  public static final class Generate extends WitAction { public Generate() { super("generate"); } }

  private static final Pattern PR = Pattern.compile("#?([1-9][0-9]{0,11})");
  private final String mode;

  WitAction(String mode) { this.mode = mode; }

  @Override
  public void actionPerformed(@NotNull AnActionEvent event) {
    if (event.getProject() != null) run(event.getProject(), null, mode);
  }

  static void run(Project project, VirtualFile file, String mode) {
    if (project.getBasePath() == null) return;
    Path repo = Path.of(project.getBasePath());
    var settings = PropertiesComponent.getInstance();
    String manual = settings.getValue("witcheck.cliJar", "");
    VirtualFile[] selected = FileEditorManager.getInstance(project).getSelectedFiles();
    VirtualFile context = file != null ? file : selected.length == 0 ? null : selected[0];
    String imported = mode.equals("configure") ? null : WitCli.fromMaven(project, context);
    String jar = imported == null ? manual : imported;
    if (mode.equals("configure") || !validJar(jar)) {
      jar = Messages.showInputDialog(project, "Importe o POM com o classificador cli ou informe o caminho local do JAR.",
          "Configurar CLI do WITCheck", null, manual, null);
      if (jar == null || jar.isBlank()) return;
      if (!validJar(jar)) {
        Messages.showErrorDialog(project, "Selecione um JAR local existente.", "WITCheck");
        return;
      }
      settings.setValue("witcheck.cliJar", jar);
      if (mode.equals("configure")) return;
    }
    Path target = file == null ? null : Path.of(file.getPath());
    String javaHome = System.getenv("JAVA_HOME");
    if (javaHome == null || javaHome.isBlank()) javaHome = System.getProperty("java.home");
    var args = new ArrayList<>(List.of(Path.of(javaHome, "bin", "java").toString(),
        "-jar", jar, "--repo", repo.toString()));
    String report = "expaths.html";
    Pull comparison = null;
    switch (mode) {
      case "inspect" -> args.addAll(List.of("--scope", "project", "--dry-run"));
      case "file" -> {
        if (target == null || !target.startsWith(repo)) return;
        args.addAll(List.of("--scope", "target", "--target", repo.relativize(target).toString(), "--dry-run"));
      }
      case "generate" -> {
        int choice = Messages.showDialog(project,
            "O código selecionado pode ser enviado ao provedor configurado no projeto.",
            "Gerar testes de exceção", new String[]{"Só lacunas medidas", "Todos os elegíveis", "Cancelar"},
            0, Messages.getQuestionIcon());
        if (choice < 0 || choice > 1) return;
        args.addAll(List.of("--generate", "--scope", "project", "--selection", choice == 0 ? "uncovered" : "all"));
      }
      case "pr" -> {
        String number = Messages.showInputDialog(project, "Número do PR no GitHub remoto origin",
            "Comparar pull request", null, "", null);
        if (number == null) return;
        var match = PR.matcher(number.strip());
        if (!match.matches()) {
          Messages.showErrorDialog(project, "Informe um número de PR, por exemplo #12.", "WITCheck");
          return;
        }
        String base = ref(project, "Branch de destino do PR no remoto origin", "main");
        if (base == null) return;
        int view = Messages.showDialog(project, "Escolha como analisar o intervalo do PR.",
            "Comparar pull request", new String[]{"Mudanças do PR", "Histórico por commit", "Cancelar"},
            0, Messages.getQuestionIcon());
        if (view < 0 || view > 1) return;
        if (view == 1) {
          args.add("--history");
          report = "history.html";
        }
        comparison = new Pull(match.group(1), base);
        args.addAll(List.of("--scope", "diff", "--dry-run"));
      }
      default -> {
        String base = ref(project, "Commit ou referência inicial", "HEAD^");
        if (base == null) return;
        String head = ref(project, "Commit ou referência final", "HEAD");
        if (head == null) return;
        args.addAll(List.of("--scope", "diff", "--base", base, "--head", head, "--dry-run"));
        if (mode.equals("history")) {
          args.add("--history");
          report = "history.html";
        }
      }
    }
    Path policy = repo.resolve(".witcheck.yml");
    if (Files.isRegularFile(policy)) args.addAll(List.of("--config", policy.toString()));
    else if (mode.equals("generate")) {
      Messages.showErrorDialog(project, "A geração requer .witcheck.yml.", "WITCheck");
      return;
    }
    launch(project, repo, args, report, comparison);
  }

  private static boolean validJar(String jar) {
    try {
      Path path = Path.of(jar);
      return path.isAbsolute() && Files.isRegularFile(path);
    } catch (InvalidPathException ignored) {
      return false;
    }
  }

  private static String ref(Project project, String prompt, String initial) {
    String value = Messages.showInputDialog(project, prompt, "WITCheck", null, initial, null);
    return value == null || value.isBlank() ? null : value.strip();
  }

  private record Pull(String number, String base) {}

  private static void launch(Project project, Path repo, List<String> args, String report, Pull pull) {
    new Task.Backgroundable(project, "WITCheck", true) {
      @Override
      public void run(@NotNull ProgressIndicator indicator) {
        Path log = null;
        try {
          Path folder = Files.createTempDirectory("witcheck-idea-");
          Path out = folder.resolve("report");
          log = folder.resolve("witcheck.log");
          if (pull != null) {
            String head = "refs/witcheck/pull/" + pull.number();
            String target = "refs/witcheck/base/" + pull.number();
            command(repo, List.of("git", "check-ref-format", "refs/heads/" + pull.base()), log, indicator);
            command(repo, List.of("git", "fetch", "--no-tags", "--no-recurse-submodules", "origin",
                "+refs/pull/" + pull.number() + "/head:" + head,
                "+refs/heads/" + pull.base() + ":" + target), log, indicator);
            Path mergeBase = folder.resolve("merge-base.txt");
            command(repo, List.of("git", "merge-base", target, head), mergeBase, indicator);
            String base = Files.readString(mergeBase).strip();
            if (!base.matches("[a-f0-9]{40,64}")) throw new IllegalStateException("Base comum do PR indisponível.");
            args.addAll(List.of("--base", base, "--head", head));
          }
          args.addAll(List.of("--out", out.toString()));
          int status = process(repo, args, log, indicator);
          Path file = out.resolve(report);
          if (!Files.isRegularFile(file)) throw new IllegalStateException("Relatório indisponível (código " + status + ").");
          ApplicationManager.getApplication().invokeLater(() -> BrowserUtil.browse(file.toUri()));
        } catch (ProcessCanceledException e) {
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

  private static void command(Path repo, List<String> args, Path log, ProgressIndicator indicator)
      throws Exception {
    if (process(repo, args, log, indicator) != 0)
      throw new IllegalStateException("O Git não conseguiu preparar a comparação do PR.");
  }

  private static int process(Path repo, List<String> args, Path log, ProgressIndicator indicator)
      throws Exception {
    var builder = new ProcessBuilder(args).directory(repo.toFile()).redirectErrorStream(true)
        .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
    builder.environment().put("GIT_TERMINAL_PROMPT", "0");
    var process = builder.start();
    try {
      while (!process.waitFor(300, TimeUnit.MILLISECONDS)) indicator.checkCanceled();
      return process.exitValue();
    } finally {
      if (process.isAlive()) {
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
      }
    }
  }
}
