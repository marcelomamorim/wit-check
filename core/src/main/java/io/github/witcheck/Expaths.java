package io.github.witcheck;

import static io.github.witcheck.Policy.*;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

final class Expaths {
  private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
  private static final Pattern TYPE = Pattern.compile("\\bnew\\s+([\\w.$]+)");

  private static List<JsonObject> paths(JsonObject method) {
    var paths = new ArrayList<JsonObject>();
    if (method == null) return paths;
    for (var wit : rows(method, "wit")) {
      String guard = str(wit, "simplifiedPathConjunction");
      if (guard.isBlank()) guard = str(wit, "pathCojunction");
      String type = str(wit, "exception");
      var match = TYPE.matcher(type);
      if (match.find()) type = match.group(1);
      if (type.isBlank() || guard.isBlank()) continue;
      var path = wit.deepCopy();
      path.addProperty("guard", guard.strip());
      path.addProperty("exception", type);
      paths.add(path);
    }
    return paths;
  }

  private static boolean matches(JsonObject path, JsonObject point) {
    return str(path, "guard").equals(str(point, "guard"))
        && str(path, "exception").equals(str(point, "exception"))
        && str(path, "throwingLine").equals(str(point, "line"));
  }

  private static JsonObject object(JsonObject parent, String key) {
    return parent != null && parent.has(key) && parent.get(key).isJsonObject()
        ? parent.getAsJsonObject(key) : new JsonObject();
  }

  static JsonArray select(JsonObject row, String selection) {
    var chosen = new JsonArray();
    if (!"PROMPT_ONLY".equals(str(row, "result"))) return chosen;
    var evidence = object(row, "evidence");
    for (var path : paths(object(row, "after"))) {
      if (!"false".equals(str(path, "maybe"))) continue;
      if (selection.equals("all") || rows(evidence, "points").stream().anyMatch(
          p -> matches(path, p) && "false".equals(str(p, "existing")))) chosen.add(path);
    }
    return chosen;
  }

  static boolean verified(JsonObject row, JsonArray selected) {
    var points = rows(object(row, "evidence"), "points");
    for (var candidate : selected) {
      var path = candidate.getAsJsonObject();
      if (points.stream().noneMatch(p -> matches(path, p) && "MATCH".equals(str(p, "oracle"))))
        return false;
    }
    return !selected.isEmpty();
  }

  private record Identity(String exception, String guard, String maybe) {}

  private static Map<Identity, JsonObject> byCondition(JsonObject method) {
    var index = new LinkedHashMap<Identity, JsonObject>();
    for (var path : paths(method)) {
      index.putIfAbsent(new Identity(str(path, "exception"), str(path, "guard"), str(path, "maybe")), path);
    }
    return index;
  }

  private static void delta(JsonArray output, JsonObject row, String commit, String parent) {
    var prior = byCondition(object(row, "before"));
    var next = byCondition(object(row, "after"));
    // A failed CFG analysis remains inconclusive even if a partial WIT trace exists.
    if ("UNMAPPED".equals(str(row, "result"))) return;
    changes(output, prior, next, str(row, "key"), commit, parent, "removed");
    changes(output, next, prior, str(row, "key"), commit, parent, "added");
  }

  private static void changes(JsonArray out, Map<Identity, JsonObject> from, Map<Identity, JsonObject> other,
                              String method, String commit, String parent, String change) {
    from.forEach((key, path) -> {
      if (other.containsKey(key)) return;
      var event = path.deepCopy();
      event.addProperty("commit", commit);
      event.addProperty("parent", parent);
      event.addProperty("method", method);
      event.addProperty("change", change);
      out.add(event);
    });
  }

  static int history(Map<String, String> args) throws Exception {
    if (!args.containsKey("--base")) throw new IllegalArgumentException("--history requires --base");
    if (args.containsKey("--responses")) throw new IllegalArgumentException("History is diagnostic only");
    Path repo = Path.of(args.getOrDefault("--repo", ".")).toRealPath();
    Path out = Path.of(args.getOrDefault("--out", "wit-check-out")).toAbsolutePath();
    String base = git(repo, "rev-parse", "--verify", "--end-of-options", args.get("--base") + "^{commit}");
    String head = git(repo, "rev-parse", "--verify", "--end-of-options", args.getOrDefault("--head", "HEAD") + "^{commit}");
    var revisions = git(repo, "rev-list", "--first-parent", "--reverse", "--max-count=101", base + ".." + head).lines().toList();
    if (revisions.size() > 100) throw new IllegalArgumentException("History supports up to 100 commits per command");
    if (!(revisions.isEmpty() ? base.equals(head) : git(repo, "rev-parse", revisions.get(0) + "^1").equals(base)))
      throw new IllegalArgumentException("Base must be on the first-parent chain of head");
    Files.createDirectories(out.getParent());
    Files.createDirectory(out);
    var events = new JsonArray();
    var commits = new JsonArray();
    int failures = 0;
    String parent = base;
    for (String commit : revisions) {
      var step = new JsonObject();
      step.addProperty("commit", commit);
      step.addProperty("parent", parent);
      Path folder = out.resolve(commit);
      var pair = new HashMap<>(args);
      pair.remove("--history");
      pair.remove("--target");
      pair.putAll(Map.of("--dry-run", "true", "--scope", "diff", "--base", parent,
          "--head", commit, "--out", folder.toString()));
      try {
        int status = WitCheck.execute(pair);
        var report = JsonParser.parseString(Files.readString(folder.resolve("wit-check-report.json"))).getAsJsonObject();
        for (var row : rows(report, "changes")) delta(events, row, commit, parent);
        step.addProperty("report", commit + "/expaths.html");
        step.addProperty("status", status == 0 ? "analyzed" : "measurement_failed");
        if (status != 0) failures++;
      } catch (Exception e) {
        failures++;
        step.addProperty("status", "unavailable");
        step.addProperty("detail", e.getMessage());
      }
      commits.add(step);
      parent = commit;
    }
    var result = new JsonObject();
    result.addProperty("base", base);
    result.addProperty("head", head);
    result.addProperty("traversal", "first-parent");
    result.add("commits", commits);
    result.add("events", events);
    Files.writeString(out.resolve("history.json"), JSON.toJson(result));
    var page = new StringBuilder(header("Histórico de caminhos excepcionais"));
    page.append("<p>Comparação com o primeiro pai de cada commit. Caminhos inferidos pelo WIT.</p>");
    for (var commit : rows(result, "commits")) {
      String id = str(commit, "commit");
      page.append("<section><h2>").append(esc(id)).append("</h2><p>Pai ")
          .append(esc(str(commit, "parent"))).append(" · ").append(esc(str(commit, "status"))).append("</p>");
      if (commit.has("report")) page.append("<a href=\"").append(esc(str(commit, "report"))).append("\">CFG e caminhos</a>");
      page.append("<ul>");
      for (var event : rows(result, "events")) if (id.equals(str(event, "commit")))
        page.append("<li>").append(esc(str(event, "change") + " · " + str(event, "method") + " · "
          + str(event, "exception") + " · " + str(event, "guard"))).append("</li>");
      page.append("</ul></section>");
    }
    Files.writeString(out.resolve("history.html"), page.toString() + "</main>");
    System.out.println("WITCheck: " + out.resolve("history.html"));
    return failures == 0 ? 0 : 1;
  }

  static void write(Path out, JsonObject report) throws IOException {
    var methods = new JsonArray();
    var page = new StringBuilder(header("Caminhos excepcionais e CFG"));
    for (var row : rows(report, "changes")) {
      var method = new JsonObject();
      String key = str(row, "key");
      method.addProperty("method", key);
      page.append("<section><h2>").append(esc(key)).append("</h2>");
      for (String side : List.of("before", "after")) {
        var source = object(row, side);
        var version = new JsonObject();
        var expaths = new JsonArray();
        for (var path : paths(source)) expaths.add(path);
        version.add("paths", expaths);
        version.add("cfg", source.has("cfg") ? source.get("cfg") : new JsonArray());
        method.add(side, version);
        if (source.size() == 0) continue;
        page.append("<details ").append(side.equals("after") ? "open" : "").append("><summary>")
            .append(side.equals("after") ? "Depois" : "Antes").append("</summary><ul>");
        for (var path : rows(version, "paths"))
          page.append("<li>").append(esc(str(path, "exception") + " · " + str(path, "guard")
              + ("true".equals(str(path, "maybe")) ? " · inferência incerta" : ""))).append("</li>");
        page.append("</ul><details><summary>Fluxo de controle</summary>");
        graph(page, rows(version, "cfg"));
        page.append("</details></details>");
      }
      methods.add(method);
      page.append("</section>");
    }
    var result = new JsonObject();
    result.add("base", report.get("base"));
    result.add("head", report.get("head"));
    result.add("methods", methods);
    Files.writeString(out.resolve("expaths.json"), JSON.toJson(result));
    Files.writeString(out.resolve("expaths.html"), page.toString() + "</main>");
  }

  private static void graph(StringBuilder page, List<JsonObject> nodes) {
    if (nodes.isEmpty()) {
      page.append("<p>CFG indisponível.</p>");
      return;
    }
    if (nodes.size() <= 160) {
      var positions = new HashMap<Integer, Integer>();
      for (int i = 0; i < nodes.size(); i++) positions.put(nodes.get(i).get("id").getAsInt(), 32 + i * 48);
      int height = nodes.size() * 48 + 24;
      page.append("<svg role=\"img\" aria-label=\"Grafo de fluxo de controle\" viewBox=\"0 0 560 ")
          .append(height).append("\" style=\"width:min(560px,100%)\">");
      for (var node : nodes) {
        int y = positions.get(node.get("id").getAsInt());
        arrows(page, node, "next", positions, y, 388, "#315c80");
        arrows(page, node, "possible_handlers", positions, y, 468, "#ab542c");
      }
      for (var node : nodes) {
        int y = positions.get(node.get("id").getAsInt());
        page.append("<rect x=\"20\" width=\"300\" height=\"30\" y=\"").append(y - 15)
            .append("\" rx=\"5\" fill=\"#e7eff7\" stroke=\"#819bb1\"/>")
            .append("<text x=\"30\" font-size=\"13\" y=\"").append(y + 4).append("\">")
            .append(esc("#" + str(node, "id") + " · linha " + str(node, "line") + " · " + node.get("tags")))
            .append("</text>");
      }
      page.append("</svg><p>Azul indica sucessor normal. Laranja indica um tratador possível.</p>");
    }
    page.append("<table><thead><tr><th>Nó</th><th>Linha</th><th>Sucessores</th><th>Tratadores possíveis</th></tr></thead><tbody>");
    for (var node : nodes)
      page.append("<tr><td>").append(esc(str(node, "id"))).append("</td><td>").append(esc(str(node, "line")))
          .append("</td><td>").append(esc(String.valueOf(node.get("next")))).append("</td><td>")
          .append(esc(String.valueOf(node.get("possible_handlers")))).append("</td></tr>");
    page.append("</tbody></table>");
  }

  private static void arrows(StringBuilder page, JsonObject node, String key, Map<Integer, Integer> positions,
                             int y, int lane, String color) {
    if (!node.has(key) || !node.get(key).isJsonArray()) return;
    for (var successor : node.getAsJsonArray(key)) {
      int to = positions.getOrDefault(successor.getAsInt(), -1);
      if (to < 0) continue;
      page.append("<path fill=\"none\" stroke=\"").append(color).append("\" d=\"M 320 ").append(y)
          .append(" H ").append(lane).append(" V ").append(to).append(" H 328\">")
          .append("<title>").append(esc("#" + str(node, "id") + " → #" + successor.getAsInt()))
          .append("</title></path><polygon fill=\"").append(color).append("\" points=\"320,").append(to)
          .append(" 329,").append(to - 4).append(" 329,").append(to + 4).append("\"/>");
    }
  }

  private static String git(Path repo, String... args) throws Exception {
    var command = new ArrayList<>(List.of("git", "-C", repo.toString()));
    command.addAll(List.of(args));
    var process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    String result = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
    if (process.waitFor() != 0) throw new IOException("Git could not resolve the history");
    return result;
  }

  private static String header(String title) {
    return "<!doctype html><html lang=\"pt-BR\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><title>"
        + esc(title) + "</title><style>body{font:16px/1.5 system-ui;color:#182331;background:#f6f8fa;margin:0}"
        + "main{max-width:900px;margin:auto;padding:32px}section{background:white;border:1px solid #d8e0e8;padding:18px;margin:12px 0}"
        + "h2,li{overflow-wrap:anywhere}h2{font-size:1rem}summary{cursor:pointer}.graph{display:flex;flex-wrap:wrap;gap:8px}"
        + ".node{background:#edf4fa;border:1px solid #9ebacf;border-radius:5px;padding:5px 10px}</style><main><h1>"
        + esc(title) + "</h1>";
  }

  private static String esc(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }
}
