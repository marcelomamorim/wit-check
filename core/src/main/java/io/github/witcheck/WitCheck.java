package io.github.witcheck;

import static io.github.witcheck.Policy.*;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

public final class WitCheck {
  private final Config c;
  private final Path home, repo, out;
  private final String scope, level, tests;
  private String base, head;
  private final List<String> options = new ArrayList<>();
  private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

  private static Path absolute(String s) {
    return Path.of(s).toAbsolutePath().normalize();
  }

  private WitCheck(Map<String, String> args) throws Exception {
    home = absolute(args.get("--home")).toRealPath();
    repo = absolute(args.getOrDefault("--repo", ".")).toRealPath();
    out = absolute(args.getOrDefault("--out", "wit-check-out"));
    c = Config.read(args.containsKey("--config") ? absolute(args.get("--config")) : null);
    scope = args.getOrDefault("--scope", c.choice("scope", "diff", "target", "project"));
    if (!Set.of("diff", "target", "project").contains(scope)) throw new IllegalArgumentException("Invalid scope");
    tests = c.get("tests", "src/test/java");
    head = args.getOrDefault("--head", "HEAD");
    base = scope.equals("diff") ? args.getOrDefault("--base", "HEAD^") : head;
    level = c.choice("validation.level", "structural", "basic", "mutation");
    boolean pit = c.enabled("mutation.enabled");
    if (!pit && (level.equals("mutation") || c.enabled("generation.triggers.surviving_mutants")))
      throw new IllegalArgumentException("Mutation requires mutation.enabled");
    options.addAll(
        List.of(
            "--src",
            c.get("source", "src/main/java"),
            "--tests",
            tests,
            "--scope",
            scope,
            "--strategy",
            c.choice("strategy", "hybrid", "wit", "baseline"),
            "--release",
            c.get("release", "17"),
            "--framework",
            c.choice("framework", "auto", "junit4", "junit5", "testng", "standalone"),
            "--timeout",
            "" + c.positive("timeout", 120),
            "--max-methods",
            "" + c.positive("max_methods", 20),
            "--intent=" + c.get("intent", "")));
    for (String option : List.of("inline_limit", "max_paths", "path_length", "stack_mb", "timeout")) {
      String key = "wit." + option;
      if (c.values().containsKey(key)) options.add("--wit-" + option.replace('_', '-') + "=" + c.positive(key, 0));
    }
    for (String resources : c.list("test_resources")) options.add("--test-resources=" + resources);
    for (String jar : c.list("dependency_jars")) {
      Path dependency = Path.of(jar);
      if (!dependency.isAbsolute()) throw new IllegalArgumentException("Use an absolute path for dependency_jars");
      options.add("--dependency-jar=" + dependency);
    }
    for (String target : c.list("targets")) options.add("--target=" + target);
    if (args.containsKey("--target")) options.add("--target=" + args.get("--target"));
    if (pit) {
      options.add("--pit=" + c.positive("mutation.max_mutants", 8));
      options.add("--mutation-scope=" + c.choice("mutation.scope", "exceptional", "method"));
      for (String pair : c.list("mutation.replacements")) options.add("--replace-type=" + pair);
    }
    for (String flag : List.of("strict", "fail-on-gap", "fail-on-survivor"))
      if (c.enabled(flag.replace('-', '_'))) options.add("--" + flag);
    Files.createDirectories(out.getParent());
    Files.createDirectory(out);
  }

  private JsonObject measure(Path dir, Path responses) throws Exception {
    Files.createDirectory(dir);
    var cmd =
        new ArrayList<>(
            List.of(
                c.get("python", "python3"),
                "-I",
                home.resolve("scripts/worker.py").toString(),
                c.choice("runtime", "docker", "local"),
                repo.toString(),
                base,
                head,
                dir.toString(),
                responses == null ? "" : responses.toRealPath().toString()));
    cmd.addAll(options);
    ProcessBuilder p = new ProcessBuilder(cmd).directory(home.toFile()).inheritIO();
    p.environment()
        .keySet()
        .retainAll(
            Set.of("PATH", "JAVA_HOME", "HOME", "LANG", "TMPDIR", "DOCKER_HOST", "DOCKER_CONTEXT"));
    if (p.start().waitFor() != 0) throw new IOException("Measurement failed. Inspect " + dir);
    var report =
        JsonParser.parseString(read(dir, "wit-check-report.json", 128000000)).getAsJsonObject();
    head = str(report, "head");
    base = str(report, "base");
    if (!head.matches("[a-f0-9]{40,64}") || !base.matches("[a-f0-9]{40,64}"))
      throw new IOException("Bad snapshot");
    return report;
  }

  private static String read(Path dir, String relative, int max) throws IOException {
    Path file = dir.resolve(relative);
    if (!file.toRealPath().equals(dir.toRealPath().resolve(relative))
        || !Files.isRegularFile(file)
        || Files.size(file) > max) throw new IOException("Invalid measurement file");
    return Files.readString(file);
  }

  private static String id(JsonObject row) {
    var id = str(row, "case");
    if (!id.matches("[a-f0-9]{20}")) throw new IllegalArgumentException("Bad case");
    return id;
  }

  private int run(Map<String, String> args) throws Exception {
    boolean requested = args.containsKey("--generate");
    boolean generate =
        c.enabled("generation.enabled")
            && !args.containsKey("--dry-run")
            && !args.containsKey("--responses");
    if ((generate || args.containsKey("--responses")) && c.get("runtime", "docker").equals("local"))
      throw new IllegalArgumentException("Use Docker for validation of generated code");
    if (requested && (args.containsKey("--responses") || args.containsKey("--dry-run")))
      throw new IllegalArgumentException("Choose one of --generate, --responses or --dry-run");
    if (requested && !generate) return generationFailure("disabled", "");
    Path initial = out.resolve("diagnostic");
    JsonObject report;
    try {
      report = measure(initial, null);
    } catch (IOException failure) {
      if (!requested) throw failure;
      return generationFailure("error",
          "Falha no diagnóstico antes da geração. Confira o Docker, o JDK, as fontes "
              + "e as dependências do projeto. " + failure.getMessage());
    }
    Map<String, Set<String>> targets = new LinkedHashMap<>();
    Map<String, JsonArray> selectedPaths = new LinkedHashMap<>();
    String selection = args.getOrDefault("--selection", c.choice("generation.selection", "triggers", "all", "uncovered"));
    if (!Set.of("triggers", "all", "uncovered").contains(selection)) throw new IllegalArgumentException("Invalid generation selection");
    for (var row : rows(report, "changes")) {
      if (selection.equals("triggers")) {
        var triggers = reasons(c, row);
        if (!triggers.isEmpty()) targets.put(id(row), triggers);
      } else {
        var paths = Expaths.select(row, selection);
        if (!paths.isEmpty()) {
          selectedPaths.put(id(row), paths);
          targets.put(id(row), Set.of(selection));
        }
      }
    }
    var generation = new JsonObject();
    if (generate || requested) {
      generation.addProperty("selection", selection);
      generation.addProperty("eligible", targets.size());
      generation.addProperty("status", targets.isEmpty() ? "no_targets" : "no_validated");
    }
    Files.writeString(out.resolve("targets.json"), gson.toJson(targets));
    Files.writeString(out.resolve("generation-paths.json"), gson.toJson(selectedPaths));
    Path latest = initial;
    if (args.containsKey("--responses")) {
      latest = out.resolve("replay");
      report = measure(latest, absolute(args.get("--responses")));
    } else if (generate && !targets.isEmpty()) {
      try {
        report = generate(args, report, initial, targets, selectedPaths, generation);
        if (generation.has("results")) latest = out.resolve(str(generation, "results")).resolve("results");
      } catch (IOException | IllegalArgumentException | IllegalStateException failure) {
        generation.addProperty("status", "error");
        generation.addProperty("detail", failure.getMessage());
      }
    }
    Path validated = Files.createDirectory(out.resolve("validated"));
    var accepted = new JsonArray();

    for (var row : rows(report, "changes")) {
      String key = id(row), name = "Wit" + key + "Test";
      if (!name.equals(str(row, "class_name"))
          || !qualifies(row, level, targets.getOrDefault(key, Set.of()), selectedPaths.get(key))) continue;
      String owner = str(row.getAsJsonObject("after"), "owner").replace('/', '.');
      if (!owner.matches("[a-zA-Z_$][\\w$]*(\\.[a-zA-Z_$][\\w$]*)*")) continue;
      String pkg = owner.substring(0, owner.lastIndexOf('.') + 1).replace('.', '/');
      Path dst = validated.resolve(tests).resolve(pkg + name + ".java").normalize();
      if (!dst.startsWith(validated)) throw new IOException("Invalid target");
      Files.createDirectories(dst.getParent());
      Files.writeString(dst, read(latest, "cases/" + key + "/" + name + ".java", 128000));
      row.addProperty("validated", level);
      accepted.add(out.relativize(dst).toString().replace(File.separatorChar, '/'));
    }
    if (!generation.isEmpty()) {
      if (!accepted.isEmpty() && !"error".equals(str(generation, "status"))) generation.addProperty("status", "validated");
      generation.add("accepted", accepted);
      var outcomes = new JsonArray();
      for (var row : rows(report, "changes")) {
        if (!targets.containsKey(id(row))) continue;
        var outcome = new JsonObject();
        outcome.addProperty("method", str(row, "key"));
        outcome.addProperty("result", str(row, "result"));
        outcome.addProperty("validated", row.has("validated"));
        if (row.has("evidence")) outcome.add("evidence", row.get("evidence"));
        for (String side : List.of("before", "after")) {
          if (!row.has(side) || !row.get(side).isJsonObject()) continue;
          var revision = row.getAsJsonObject(side);
          if (revision.has("test")) outcome.add(side + "_test", revision.get("test"));
        }
        outcomes.add(outcome);
      }
      generation.add("outcomes", outcomes);
      report.add("generation", generation);
      Files.writeString(out.resolve("generation.json"), gson.toJson(generation));
    }
    Files.writeString(out.resolve("wit-check-report.json"), gson.toJson(report));
    for (String f : List.of("index.html", "wit-check-pr-comment.md"))
      Files.writeString(out.resolve(f), read(latest, f, 64000000));
    Expaths.write(out, report);
    System.out.println("WITCheck: " + out + " (" + targets.size() + " eligible targets)");
    if (requested && accepted.isEmpty()) return 1;
    if ("error".equals(str(generation, "status"))) return 1;
    return report.get("verification_exit").getAsInt();
  }

  private int generationFailure(String status, String detail) throws IOException {
    var generation = new JsonObject();
    generation.addProperty("status", status);
    if (!detail.isBlank()) generation.addProperty("detail", detail);
    generation.addProperty("eligible", 0);
    generation.add("accepted", new JsonArray());
    Files.writeString(out.resolve("generation.json"), gson.toJson(generation));
    var report = new JsonObject();
    report.add("generation", generation);
    Expaths.write(out, report);
    return 1;
  }

  private JsonObject generate(Map<String, String> args, JsonObject report, Path initial,
                              Map<String, Set<String>> targets, Map<String, JsonArray> selectedPaths,
                              JsonObject generation) throws Exception {
    var limit = c.positive("generation.max_attempts_per_target", 2);
    if (limit > 2) throw new IllegalArgumentException("At most two attempts");
    var budget = new Budget(c, args.getOrDefault("--pr", ""));
    var provider = new Provider(c);
    generation.addProperty("provider", provider.provider);
    generation.addProperty("model", provider.model);
    int received = 0, skipped = 0;
    options.add("--model=" + provider.model);
    Path answers = Files.createDirectory(out.resolve("responses"));
    var pending = new LinkedHashSet<>(targets.keySet());
    for (int n = 1; n <= limit && !pending.isEmpty(); n++) {
      Path round = Files.createDirectory(out.resolve("attempt-" + n));
      boolean changed = false;
      for (var row : rows(report, "changes")) {
        String key = id(row);
        if (!pending.contains(key)) continue;
        String prompt = read(initial, "cases/" + key + "/prompt.txt", 128000);
        if (selectedPaths.containsKey(key)) {
          prompt = prompt.replace("Use one @Test method,", "Use a separate @Test method for each requested path,");
          prompt += "\nRequired exception paths. Exercise each listed condition and verify the expected exception:\n"
              + gson.toJson(selectedPaths.get(key));
        }
        if (n > 1)
          prompt +=
              "\nPrevious result: "
                  + str(row, "result")
                  + ". Correct this test to meet the requested evidence: "
                  + read(answers, key + ".txt", 128000);
        String hash =
            HexFormat.of()
                .formatHex(
                    MessageDigest.getInstance("SHA-256")
                        .digest(
                            (head
                                    + "|"
                                    + provider.provider
                                    + "|"
                                    + provider.model
                                    + "|"
                                    + key
                                    + "|"
                                    + prompt)
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Files.writeString(round.resolve(key + ".prompt"), prompt);
        String answer;
        try {
          answer = provider.generate(prompt, budget, hash);
        } catch (IOException | IllegalStateException | IllegalArgumentException failure) {
          String detail = Objects.toString(failure.getMessage(), failure.getClass().getSimpleName());
          generation.addProperty("detail", detail);
          generation.addProperty("status", "error");
          Files.writeString(round.resolve(key + ".error"), detail);
          break;
        }
        if (answer == null) {
          pending.remove(key);
          skipped++;
          Files.writeString(round.resolve(key + ".skip"), "Budget or duplicate");
          continue;
        }
        Files.writeString(round.resolve(key + ".txt"), answer);
        Files.writeString(answers.resolve(key + ".txt"), answer);
        received++;
        changed = true;
      }
      if (!changed) break;
      report = measure(round.resolve("results"), answers);
      generation.addProperty("results", round.getFileName().toString());
      report.addProperty("provider", provider.provider);
      for (var row : rows(report, "changes")) {
        String key = id(row);
        if (pending.contains(key)
            && (qualifies(row, level, targets.get(key), selectedPaths.get(key))
                || Set.of("ABSTAIN", "POSSIBLE_REGRESSION", "INCONCLUSIVE")
                    .contains(str(row, "result")))) pending.remove(key);
      }
      if ("error".equals(str(generation, "status"))) break;
    }
    generation.addProperty("received", received);
    generation.addProperty("skipped", skipped);
    if (received == 0 && skipped > 0) generation.addProperty("status", "budget_or_duplicate");
    return report;
  }

  public static int execute(String... argv) throws Exception {
    var args = new HashMap<String, String>();
    for (int i = 0; i < argv.length; i++) {
      String key = argv[i];
      if (!Set.of(
              "--home",
              "--repo",
              "--config",
              "--out",
              "--base",
              "--head",
              "--pr",
              "--responses",
              "--dry-run", "--generate", "--scope", "--target", "--selection", "--history")
          .contains(key)) throw new IllegalArgumentException("Unknown argument " + key);
      args.put(key, Set.of("--dry-run", "--generate", "--history").contains(key) ? "true" : argv[++i]);
    }
    if (args.containsKey("--home")) return execute(args);
    try (var runtime = RuntimeHome.open()) {
      args.put("--home", runtime.path().toString());
      return execute(args);
    }
  }

  static int execute(Map<String, String> args) throws Exception {
    return args.containsKey("--history") ? Expaths.history(args) : new WitCheck(args).run(args);
  }

  private static boolean qualifies(JsonObject row, String level, Set<String> reasons, JsonArray paths) {
    if (paths == null) return Policy.qualifies(row, level, reasons);
    return Policy.qualifies(row, level, Set.of()) && Expaths.verified(row, paths);
  }

  public static void main(String... argv) throws Exception {
    System.exit(execute(argv));
  }
}
