package witcheck.runtime;

import java.util.concurrent.ConcurrentHashMap;

public final class Probe {
  private static final java.util.Set<String> seen = ConcurrentHashMap.newKeySet();
  private static final ThreadLocal<String> branch = new ThreadLocal<>();
  private static final ThreadLocal<String> current = new ThreadLocal<>();

  public static void begin(String id) {
    current.set(id);
    branch.remove();
  }

  public static void end() {
    current.remove();
    branch.remove();
  }

  public static void hit(String id, boolean forks) {
    String test = current.get();
    if (test != null && seen.add(test + "\t" + id))
      System.err.println("WITCHECK-TEST " + test + "\t" + id);
    String from = branch.get();
    branch.remove();
    if (from != null && seen.add(from + "->" + id))
      System.err.println("WITCHECK-EDGE " + from + "->" + id);
    if (forks) branch.set(id);
    if (seen.add(id)) System.err.println("WITCHECK-HIT " + id);
  }
}
