package io.github.witcheck;

import static org.junit.Assert.*;

import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class BudgetTest {
  @Rule public TemporaryFolder folder = new TemporaryFolder();

  @Test
  public void reservesBeforeDispatchAndRetainsReservationsAcrossRuns() throws Exception {
    var config =
        new Config(
            Map.of(
                "generation.billing", "paid",
                "generation.max_requests", 2,
                "generation.max_cost_per_request_usd", "0.01",
                "generation.max_cost_per_run_usd", "0.02",
                "generation.max_cost_per_pr_usd", "0.02",
                "storage.type", "file",
                "storage.path", folder.getRoot().toPath().resolve("budget").toString()));
    Budget first = new Budget(config, "repo/project/1");
    assertTrue(first.reserve("one"));
    Budget second = new Budget(config, "repo/project/1");
    assertFalse(second.reserve("one"));
    assertTrue(second.reserve("two"));
    assertFalse(second.reserve("three"));
    assertTrue(new Budget(config, "repo/project/2").reserve("one"));
  }

  @Test
  public void chargesWithinRunWithoutHistory() throws Exception {
    var config =
        new Config(
            Map.of(
                "generation.billing", "paid",
                "generation.max_requests", 2,
                "generation.max_cost_per_request_usd", "0.01",
                "generation.max_cost_per_run_usd", "0.01"));
    Budget budget = new Budget(config, "");
    assertTrue(budget.reserve("a"));
    assertFalse(budget.reserve("b"));
  }
}
