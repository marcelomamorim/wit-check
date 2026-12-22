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
    page.append("<p>O WIT compara cada commit com seu primeiro pai. Uma condição alterada pode aparecer como remoção e adição.</p>");
    filters(page, "Método, exceção, condição ou commit", true, "history.json");
    if (events.isEmpty()) page.append("<p>Nenhuma mudança inferida no intervalo analisado.</p>");
    var eventsByCommit = new LinkedHashMap<String, List<JsonObject>>();
    for (var event : rows(result, "events"))
      eventsByCommit.computeIfAbsent(str(event, "commit"), k -> new ArrayList<>()).add(event);
    for (var commit : rows(result, "commits")) {
      String id = str(commit, "commit");
      String status = str(commit, "status");
      page.append("<section data-group><h2><code>").append(esc(id)).append("</code></h2><p>Primeiro pai <code>")
          .append(esc(str(commit, "parent"))).append("</code> · ")
          .append(status.equals("analyzed") ? "Analisado" : "Medição incompleta").append("</p>");
      if (commit.has("detail")) page.append("<p>").append(esc(str(commit, "detail"))).append("</p>");
      if (commit.has("report")) page.append("<a href=\"").append(esc(str(commit, "report"))).append("\">Abrir CFG e caminhos</a>");
      var stepEvents = eventsByCommit.getOrDefault(id, List.of());
      for (var event : stepEvents) {
        String change = str(event, "change");
        page.append("<article data-item data-change=\"").append(esc(change))
            .append("\" data-commit=\"").append(esc(id)).append("\"><p class=\"badge\">")
            .append(change.equals("added") ? "Adicionado" : "Removido").append("</p><h3>")
            .append(esc(str(event, "method"))).append("</h3>");
        describePath(page, event);
        page.append("</article>");
      }
      if (stepEvents.isEmpty()) page.append("<p>Sem mudanças registradas neste commit.</p>");
      page.append("</section>");
    }
    Files.writeString(out.resolve("history.html"), finish(page));
    System.out.println("WITCheck: " + out.resolve("history.html"));
    return failures == 0 ? 0 : 1;
  }

  static void write(Path out, JsonObject report) throws IOException {
    var methods = new JsonArray();
    var page = new StringBuilder(header("Caminhos excepcionais e CFG"));
    page.append("<p>Explore as condições inferidas pelo WIT e o grafo de fluxo de controle do bytecode. "
        + "Um nó de lançamento ou uma aresta de tratamento indica uma possibilidade estrutural.</p>");
    filters(page, "Método, exceção ou condição", false, "expaths.json");
    for (var row : rows(report, "changes")) {
      var method = new JsonObject();
      String key = str(row, "key");
      method.addProperty("method", key);
      page.append("<section data-item><h2>").append(esc(key)).append("</h2>");
      if (object(row, "before").size() != 0 && object(row, "after").size() != 0) {
        var diff = new JsonArray();
        delta(diff, row, str(report, "head"), str(report, "base"));
        method.add("changes", diff);
        if (!diff.isEmpty()) {
          page.append("<details open><summary>Mudanças inferidas</summary>");
          for (var entry : diff) {
            var event = entry.getAsJsonObject();
            String change = str(event, "change");
            page.append("<article data-change=\"").append(esc(change)).append("\"><span class=\"badge\">")
                .append(change.equals("added") ? "Adicionado" : "Removido").append("</span>");
            describePath(page, event);
            page.append("</article>");
          }
          page.append("</details>");
        }
      }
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
            .append(side.equals("after") ? "Depois" : "Antes").append(" · ").append(expaths.size())
            .append(" caminho(s)</summary><div class=\"version\">");
        for (var path : rows(version, "paths")) {
          page.append("<article>");
          describePath(page, path);
          if (str(path, "throwingLine").matches("[1-9][0-9]*"))
            page.append("<button type=\"button\" data-highlight=\"").append(esc(str(path, "throwingLine")))
                .append("\">Localizar lançamento no grafo</button>");
          page.append("</article>");
        }
        if (expaths.isEmpty()) page.append("<p>Nenhuma condição de exceção foi inferida.</p>");
        page.append("<details class=\"flow\"><summary>Explorar o grafo</summary>");
        graph(page, rows(version, "cfg"));
        page.append("</details></div></details>");
      }
      methods.add(method);
      page.append("</section>");
    }
    var result = new JsonObject();
    result.add("base", report.get("base"));
    result.add("head", report.get("head"));
    result.add("methods", methods);
    Files.writeString(out.resolve("expaths.json"), JSON.toJson(result));
    Files.writeString(out.resolve("expaths.html"), finish(page));
  }

  private static void graph(StringBuilder page, List<JsonObject> nodes) {
    if (nodes.isEmpty()) {
      page.append("<p>CFG indisponível.</p>");
      return;
    }
    if (nodes.size() <= 500) {
      page.append("<div class=\"graph-tools\"><button type=\"button\" data-zoom=\"in\" aria-label=\"Ampliar grafo\">+</button>"
          + "<button type=\"button\" data-zoom=\"out\" aria-label=\"Reduzir grafo\">−</button>"
          + "<button type=\"button\" data-zoom=\"reset\">Restaurar</button>"
          + "<label><input type=\"checkbox\" data-handlers checked> Tratadores possíveis</label></div>"
          + "<p class=\"graph-note\" aria-live=\"polite\">Selecione um nó para ver seus sucessores.</p>"
          + "<div class=\"viewport\" tabindex=\"0\" aria-label=\"Área rolável do grafo\">");
      var positions = new HashMap<Integer, Integer>();
      for (int i = 0; i < nodes.size(); i++) positions.put(nodes.get(i).get("id").getAsInt(), 32 + i * 48);
      int height = nodes.size() * 48 + 24;
      page.append("<svg role=\"img\" aria-label=\"Grafo de fluxo de controle\" viewBox=\"0 0 560 ")
          .append(height).append("\" width=\"560\">");
      for (var node : nodes) {
        int y = positions.get(node.get("id").getAsInt());
        arrows(page, node, "next", positions, y, 388, "#315c80");
        arrows(page, node, "possible_handlers", positions, y, 468, "#ab542c");
      }
      for (var node : nodes) {
        int y = positions.get(node.get("id").getAsInt());
        boolean throwing = node.get("tags").toString().contains("\"ATHROW\"");
        page.append("<g role=\"button\" tabindex=\"0\" class=\"cfg-node")
            .append(throwing ? " throwing" : "").append("\" data-node=\"").append(esc(str(node, "id")))
            .append("\" data-line=\"").append(esc(str(node, "line"))).append("\" data-info=\"")
            .append(esc("Nó " + str(node, "id") + " · linha " + str(node, "line") + " · opcode "
                + str(node, "opcode") + " · sucessores " + node.get("next")
                + " · tratadores possíveis " + node.get("possible_handlers"))).append("\">");
        page.append("<rect x=\"20\" width=\"300\" height=\"30\" y=\"").append(y - 15)
            .append("\" rx=\"5\" fill=\"#e7eff7\" stroke=\"#819bb1\"/>")
            .append("<text x=\"30\" font-size=\"13\" y=\"").append(y + 4).append("\">")
            .append(esc("#" + str(node, "id") + " · linha " + str(node, "line") + " · " + node.get("tags")))
            .append("</text></g>");
      }
      page.append("</svg></div><p class=\"legend\">Azul · fluxo normal. Laranja tracejado · tratador possível. Vermelho · lançamento explícito.</p>");
    }
    else page.append("<p>CFG grande. Consulte as arestas na tabela.</p>");
    page.append("<details><summary>Tabela de nós e arestas</summary><table><thead><tr><th>Nó</th><th>Linha</th><th>Sucessores</th><th>Tratadores possíveis</th></tr></thead><tbody>");
    for (var node : nodes)
      page.append("<tr><td>").append(esc(str(node, "id"))).append("</td><td>").append(esc(str(node, "line")))
          .append("</td><td>").append(esc(String.valueOf(node.get("next")))).append("</td><td>")
          .append(esc(String.valueOf(node.get("possible_handlers")))).append("</td></tr>");
    page.append("</tbody></table></details>");
  }

  private static void arrows(StringBuilder page, JsonObject node, String key, Map<Integer, Integer> positions,
                             int y, int lane, String color) {
    if (!node.has(key) || !node.get(key).isJsonArray()) return;
    for (var successor : node.getAsJsonArray(key)) {
      int to = positions.getOrDefault(successor.getAsInt(), -1);
      if (to < 0) continue;
      page.append("<g").append(key.equals("possible_handlers") ? " class=\"handler\"" : "").append(">");
      page.append("<path fill=\"none\" stroke=\"").append(color).append("\" d=\"M 320 ").append(y)
          .append(" H ").append(lane).append(" V ").append(to).append(" H 328\">")
          .append("<title>").append(esc("#" + str(node, "id") + " → #" + successor.getAsInt()))
          .append("</title></path><polygon fill=\"").append(color).append("\" points=\"320,").append(to)
          .append(" 329,").append(to - 4).append(" 329,").append(to + 4).append("\"/></g>");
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

  private static void describePath(StringBuilder page, JsonObject path) {
    page.append("<p><strong>").append(esc(str(path, "exception"))).append("</strong> ")
        .append("quando <code>").append(esc(str(path, "guard"))).append("</code></p>");
    String line = str(path, "throwingLine");
    if (!line.isBlank()) page.append("<span class=\"badge\">Linha ").append(esc(line)).append("</span>");
    if ("true".equals(str(path, "maybe"))) page.append("<span class=\"badge uncertain\">Inferência incerta</span>");
    String examples = str(path, "z3Inputs");
    if (!examples.isBlank()) page.append("<details><summary>Exemplos de entrada inferidos</summary><pre>")
        .append(esc(examples)).append("</pre></details>");
  }

  private static void filters(StringBuilder page, String prompt, boolean history, String json) {
    page.append("<div class=\"filters\"><label>Pesquisar <input type=\"search\" id=\"search\" placeholder=\"")
        .append(esc(prompt)).append("\"></label>");
    if (history) page.append("<label>Mudança <select id=\"change\"><option value=\"\">Todas</option>"
        + "<option value=\"added\">Adicionadas</option><option value=\"removed\">Removidas</option></select></label>");
    page.append("<a href=\"").append(json).append("\">Abrir JSON</a></div><p id=\"result-count\" aria-live=\"polite\"></p>");
  }

  private static String header(String title) throws IOException {
    return "<!doctype html><html lang=\"pt-BR\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">"
        + "<title>" + esc(title) + "</title><style>" + resource("explorer.css") + "</style>"
        + "<main><header><b>WITCheck</b><h1>" + esc(title) + "</h1></header>";
  }

  private static String finish(StringBuilder page) throws IOException {
    return page + "</main><script>" + resource("explorer.js") + "</script></html>";
  }

  private static String resource(String name) throws IOException {
    try (var input = Expaths.class.getResourceAsStream("/wit-report/" + name)) {
      if (input == null) throw new IOException("Missing report resource " + name);
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static String esc(String value) {
    return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }
}
