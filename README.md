# WITCheck

**Just-in-Time Exception Regression Test Generation for Pull Requests.**

`WITCheck` analyzes changed Java methods in a Pull Request, extracts exceptional-behavior context (via external **WIT** static analysis JSON or its built-in lightweight source guard analyzer), generates targeted regression tests using research-backed prompting strategies (`wit`, `baseline`, `hybrid`), validates compilation/execution, and outputs CI/CD-ready JSON and PR Markdown reports.

## Pipeline Overview

```text
PR git diff (*.java)
  -> Extract changed Java methods
  -> Extract exception guards & WIT preconditions (wit-json or built-in analyzer)
  -> Generate tests with LLM (strategy: wit | baseline | hybrid)
  -> Compile & run standalone tests in isolated sandbox (javac/java)
  -> Emit JSON report + PR Markdown comment / GitHub Step Summary
```

## Prompt Strategies

| Strategy | Behavior |
|---|---|
| `wit` | Surgical focus on WIT exception preconditions and entry guards (`requireNonNull`, `check*`, conditional `throw`). |
| `baseline` | Generic unit-test prompt without WIT context (`sem-wit`). |
| `hybrid` *(default)* | Combines WIT preconditions with explicit instructions to bypass initial guards and reach deeper exception branches, mitigating early-exit blindness. |

## Quick Start (GitHub Actions)

Add `.github/workflows/wit-check.yml` to any Java repository:

```yaml
name: WITCheck PR Regression Check

on:
  pull_request:
    paths: ["**/*.java"]

permissions:
  contents: read
  pull-requests: write

jobs:
  wit-check:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
        with:
          fetch-depth: 0
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: "17"
      - uses: marcelomamorim/wit-check@v1
        with:
          strategy: hybrid
          provider: openai # openai | anthropic | gemini | dry-run
          api-key: ${{ secrets.LLM_API_KEY }}
          only-exceptional: "true"
          validate: "true"
          post-comment: "true"
```

## Quick Start (Local CLI / GitLab CI / Jenkins)

Requires **Python 3.9+** (zero third-party runtime dependencies) and optionally **JDK (`javac`/`java`)** for `--validate`.

```bash
# Run offline dry-run on an example Java file with compilation/execution check
python3 -m wit_check \
  --files examples/LinkPermissionDemo.java \
  --strategy hybrid \
  --provider dry-run \
  --only-exceptional \
  --validate

# Analyze a real PR diff using an LLM provider + optional WIT JSON
export OPENAI_API_KEY="sk-..."
python3 -m wit_check \
  --base origin/main \
  --head HEAD \
  --wit-json path/to/wit_filtered.json \
  --strategy hybrid \
  --provider openai \
  --only-exceptional \
  --validate \
  --output-dir wit-check-out
```

## Running Tests

```bash
python3 -m unittest discover -s tests -v
```

## Roadmap (v2+)

- Native Maven/Gradle JUnit 5 test runner integration.
- Bytecode-level ASM CFG exception-targeted mutation check on PR diffs (PIT integration).
- SARIF output for GitHub Code Scanning.
