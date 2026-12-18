package io.github.witcheck;

import com.google.gson.*;
import java.util.*;

final class Policy {
  static String str(JsonObject o, String key) {
    return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
  }

  static List<JsonObject> rows(JsonObject o, String key) {
    List<JsonObject> result = new ArrayList<>();
    if (o.has(key)) for (var value : o.getAsJsonArray(key)) result.add(value.getAsJsonObject());
    return result;
  }

  static boolean missing(JsonObject p) {
    return "false".equals(str(p, "existing")) && !str(p, "guard").isBlank();
  }

  static boolean weak(JsonObject p) {
    var checks = p.getAsJsonObject("checks");
    return !checks.keySet().isEmpty()
        && checks.entrySet().stream().allMatch(e -> e.getValue().getAsString().equals("BROAD"));
  }

  static Set<String> reasons(Config c, JsonObject change) {
    Set<String> reasons = new LinkedHashSet<>();
    if (!"PROMPT_ONLY".equals(str(change, "result"))) return reasons;
    var evidence = change.getAsJsonObject("evidence");
    if (!"PASS".equals(str(change.getAsJsonObject("after"), "measurement"))) return reasons;
    if (c.enabled("generation.triggers.new_exception_paths")
        && evidence.getAsJsonArray("added").size() > 0) reasons.add("new");
    for (var point : rows(evidence, "points")) {
      if (c.enabled("generation.triggers.uncovered_paths") && missing(point))
        reasons.add("uncovered");
      if (c.enabled("generation.triggers.insufficient_oracles") && weak(point))
        reasons.add("oracle");
    }
    if (c.enabled("generation.triggers.surviving_mutants")
        && evidence.getAsJsonArray("survivors").size() > 0) reasons.add("survivor");
    return reasons;
  }

  static boolean qualifies(JsonObject change, String level, Set<String> reasons) {
    if (!Set.of("PASS", "BEHAVIOR_CHANGE").contains(str(change, "result"))) return false;
    var evidence = change.getAsJsonObject("evidence");
    boolean matched = false, structural = false;
    for (var point : rows(evidence, "points")) {
      if (!str(point, "oracle").equals("MATCH")) continue;
      matched = true;
      boolean added = false;
      for (var pair : evidence.getAsJsonArray("added"))
        if (pair.getAsJsonArray().get(0).getAsString().equals(str(point, "exception"))
            && pair.getAsJsonArray().get(1).getAsString().equals(str(point, "guard"))) added = true;
      if (reasons.isEmpty()
          || reasons.contains("new") && added
          || reasons.contains("uncovered") && missing(point)
          || reasons.contains("oracle") && weak(point)
          || reasons.contains("survivor")) structural = true;
    }
    boolean killed =
        rows(change, "mutants").stream()
            .anyMatch(
                m ->
                    str(m, "existing").equals("SURVIVED")
                        && str(m, "generated").startsWith("KILLED_"));
    if (reasons.equals(Set.of("survivor")) && !killed) return false;
    return switch (level) {
      case "basic" -> matched;
      case "structural" -> structural;
      case "mutation" -> structural && killed;
      default -> false;
    };
  }
}
