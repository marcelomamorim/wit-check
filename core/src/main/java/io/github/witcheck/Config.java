package io.github.witcheck;

import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

record Config(Map<String, Object> values) {
  static Config read(Path path) throws Exception {
    Map<String, Object> map = new HashMap<>();
    if (path != null) {
      var options = new LoaderOptions();
      options.setAllowDuplicateKeys(false);
      options.setMaxAliasesForCollections(0);
      Object data = new Yaml(new SafeConstructor(options)).load(Files.readString(path));
      if (!(data instanceof Map<?, ?> root))
        throw new IllegalArgumentException("Expected YAML mapping");
      flatten(map, "", root);
    }
    return new Config(map);
  }

  static void flatten(Map<String, Object> out, String prefix, Map<?, ?> map) {
    map.forEach(
        (key, value) -> {
          String full = prefix + key;
          if (value instanceof Map<?, ?> nested) flatten(out, full + ".", nested);
          else if (value == null || out.putIfAbsent(full, value) != null)
            throw new IllegalArgumentException("Invalid config: " + full);
        });
  }

  String get(String key, String fallback) {
    return values.getOrDefault(key, fallback).toString();
  }

  boolean enabled(String key) {
    return Boolean.TRUE.equals(values.get(key));
  }

  String required(String key) {
    String s = get(key, "");
    if (s.isBlank()) throw new IllegalArgumentException("Required: " + key);
    return s;
  }

  int positive(String key, int fallback) {
    int n = Integer.parseInt(get(key, "" + fallback));
    if (n < 1) throw new IllegalArgumentException("Positive limit required: " + key);
    return n;
  }

  BigDecimal amount(String key) {
    var n = new BigDecimal(required(key));
    if (n.signum() <= 0 || Math.abs((long) n.scale()) > 14)
      throw new IllegalArgumentException("Invalid amount: " + key);
    return n;
  }

  List<String> list(String key) {
    if (!values.containsKey(key)) return List.of();
    return values.get(key) instanceof List<?> l
        ? l.stream().map(Object::toString).toList()
        : List.of(required(key));
  }

  String choice(String key, String... allowed) {
    String v = get(key, allowed[0]);
    if (!List.of(allowed).contains(v)) throw new IllegalArgumentException("Invalid " + key);
    return v;
  }
}
