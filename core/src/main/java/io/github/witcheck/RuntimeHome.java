package io.github.witcheck;

import java.io.IOException;
import java.nio.file.*;
import java.util.Comparator;
import java.util.jar.JarFile;

record RuntimeHome(Path path) implements AutoCloseable {
  static RuntimeHome open() throws Exception {
    Path artifact = Path.of(RuntimeHome.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    Path root = Files.createTempDirectory("witcheck-runtime-");
    RuntimeHome runtime = new RuntimeHome(root);
    try {
      if (Files.isDirectory(artifact)) {
        Path resources = artifact.resolve("wit-runtime");
        try (var entries = Files.walk(resources)) {
          for (Path entry : entries.filter(Files::isRegularFile).toList()) {
            Path destination = root.resolve(resources.relativize(entry));
            Files.createDirectories(destination.getParent());
            Files.copy(entry, destination);
          }
        }
      } else {
        try (var jar = new JarFile(artifact.toFile())) {
          for (var entry : jar.stream().filter(e -> !e.isDirectory() && e.getName().startsWith("wit-runtime/")).toList()) {
            Path destination = root.resolve(entry.getName().substring("wit-runtime/".length())).normalize();
            if (!destination.startsWith(root)) throw new IOException("Invalid runtime entry");
            Files.createDirectories(destination.getParent());
            try (var stream = jar.getInputStream(entry)) {
              Files.copy(stream, destination);
            }
          }
        }
      }
      if (!Files.isRegularFile(root.resolve("scripts/worker.py"))) throw new IOException("Missing WITCheck runtime");
      return runtime;
    } catch (Exception error) {
      runtime.close();
      throw error;
    }
  }

  public void close() throws IOException {
    try (var entries = Files.walk(path)) {
      for (Path entry : entries.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(entry);
    }
  }
}
