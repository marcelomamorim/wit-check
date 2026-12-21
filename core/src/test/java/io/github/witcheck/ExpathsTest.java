package io.github.witcheck;

import static org.junit.Assert.*;

import com.google.gson.JsonParser;
import org.junit.Test;

public class ExpathsTest {
  @Test
  public void excludesUnknownCoverageFromUncoveredSelection() {
    var row = JsonParser.parseString("""
        {
          "result":"PROMPT_ONLY",
          "after":{"wit":[
            {"exception":"throw new IllegalArgumentException()", "pathCojunction":"x < 0", "throwingLine":4, "maybe":false},
            {"exception":"throw new IllegalArgumentException()", "pathCojunction":"x > 8", "throwingLine":5, "maybe":false},
            {"exception":"throw new NullPointerException()", "pathCojunction":"obj == null", "throwingLine":6, "maybe":true}
          ]},
          "evidence":{"points":[
            {"exception":"IllegalArgumentException","guard":"x < 0", "line":4,"existing":false,"oracle":"MATCH"},
            {"exception":"IllegalArgumentException","guard":"x > 8", "line":5,"existing":null,"oracle":"NOT_EVALUATED"}
          ]}
        }
        """).getAsJsonObject();
    var all = Expaths.select(row, "all");
    var uncovered = Expaths.select(row, "uncovered");
    assertEquals(2, all.size());
    assertEquals(1, uncovered.size());
    assertTrue(Expaths.verified(row, uncovered));
    assertFalse(Expaths.verified(row, all));
  }
}
