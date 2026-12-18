package io.github.witcheck;

import static java.nio.file.StandardOpenOption.*;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Pessimistic reservations are retained on timeouts and process crashes. */
final class Budget {
  private final int limit;
  private final String pr;
  private final Path journal;
  private final BigDecimal price, perRun, perPr;
  private int used;
  private final Set<String> seen = new HashSet<>();

  Budget(Config c, String pr) {
    this.pr = pr;
    limit = c.positive("generation.max_requests", 0);
    boolean paid = c.required("generation.billing").equals("paid");
    journal =
        c.choice("storage.type", "none", "file").equals("file")
            ? Path.of(c.required("storage.path")).toAbsolutePath()
            : null;
    if (journal != null && !pr.matches("[a-zA-Z0-9_./-]+"))
      throw new IllegalArgumentException("Provide --pr owner/repo/number");
    price = paid ? c.amount("generation.max_cost_per_request_usd") : BigDecimal.ZERO;
    perRun = paid ? c.amount("generation.max_cost_per_run_usd") : BigDecimal.ZERO;
    perPr = paid && journal != null ? c.amount("generation.max_cost_per_pr_usd") : BigDecimal.ZERO;
  }

  synchronized boolean reserve(String key) throws Exception {
    if (used >= limit
        || price.multiply(BigDecimal.valueOf(used + 1L)).compareTo(perRun) > 0
        || seen.contains(key)) return false;
    if (journal != null) {
      Files.createDirectories(journal.getParent());
      try (var f = FileChannel.open(journal, CREATE, WRITE, APPEND, LinkOption.NOFOLLOW_LINKS);
          var lock = f.lock()) {
        BigDecimal sum = price;
        for (String line : Files.readAllLines(journal)) {
          String[] fields = line.split(" ");
          if (fields.length != 3) throw new IllegalStateException("Invalid budget journal");
          if (fields[0].equals(pr)) {
            if (fields[1].equals(key)) return false;
            sum = sum.add(new BigDecimal(fields[2]));
          }
        }
        if (sum.compareTo(perPr) > 0) return false;
        ByteBuffer row =
            StandardCharsets.UTF_8.encode(pr + " " + key + " " + price.toPlainString() + "\n");
        while (row.hasRemaining()) f.write(row);
        f.force(true);
      }
    }
    seen.add(key);
    used++;
    return true;
  }
}
