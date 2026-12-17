# WITCheck

`8bb352631740` → `bec30ff404ea`

JUnit (base / head): PASS / PASS

| JVM target | Existing sites (base → head) | New sites hit by generated test | Result | PIT killed / evaluated |
|---|---|---|---|---|
| `org.apache.commons.lang3.builder.DiffBuilder#append(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)Lorg/apache/commons/lang3/builder/DiffBuilder;` | n/a → 0/1 | 1 | BEHAVIOR_CHANGE | — |
| `org.apache.commons.lang3.builder.DiffBuilder#append(Ljava/lang/String;[Ljava/lang/Object;[Ljava/lang/Object;)Lorg/apache/commons/lang3/builder/DiffBuilder;` | n/a → 0/1 | 1 | BEHAVIOR_CHANGE | — |

Sites are throw instructions, handler entries and candidate validation calls. A hit alone does not establish the whole path or the correctness of an exception. Review behavioral differences against the intended change.

### `org.apache.commons.lang3.builder.DiffBuilder#append(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)Lorg/apache/commons/lang3/builder/DiffBuilder;`
- before: 0 WIT entries, measurement PASS
- after: 1 WIT entries, measurement PASS
  - Uncovered sites: L839 #6 ATHROW
  - Uncovered branches toward sites: L838 1→2

### `org.apache.commons.lang3.builder.DiffBuilder#append(Ljava/lang/String;[Ljava/lang/Object;[Ljava/lang/Object;)Lorg/apache/commons/lang3/builder/DiffBuilder;`
- before: 0 WIT entries, measurement PASS
- after: 1 WIT entries, measurement PASS
  - Uncovered sites: L923 #6 ATHROW
  - Uncovered branches toward sites: L922 1→2
