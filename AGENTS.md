# AGENTS.md — Code Review Pipeline

Project-specific rules for agents working in this repository. Global rules in `~/.grok/AGENTS.md` also apply.

## Versioning

- **Maven:** `1.1.0-SNAPSHOT` in `pom.xml` (development after the 1.0.0 release line)
- **Javadoc `@since`:** `1.0.0` on all first-release public API; bump `@since` only when adding API in a later release

## Architecture / langchain4j

- **Orchestration:** Plain Java workflow — ingest → classify → `LlmReviewService` (per-ruleset prompts) → `LlmSummarizeService` → report; optional `ReviewChatOrchestrator` for follow-up
- **langchain4j role:** `ChatModel` / `StreamingChatModel`, message types, `TokenUsage` extraction (`ChatModelFactory`, `StreamingLlmClient`, `LlmTokenLedger`)
- **Not used:** `langchain4j-agentic`, `AiServices`, `@Tool`, framework `ChatMemory` — intentional; specialists are stateless single-shot completions with custom batching and output sanitization
- **Terminology:** "Agents" in this repo = ruleset-scoped prompt personas, not langchain4j `@Agent` interfaces

## Backlog (TODO.md + GitHub Issues)

Hybrid tracker:

- **`TODO.md`** — thin index: task ID, status, issue link (offline-friendly)
- **GitHub Issues** — acceptance criteria, design, discussion ([open issues](https://github.com/sdempsay/agentic-review-tool/issues))
- **`ACTIONS.md`** — work log when tasks ship

**When starting work:** read TODO row → `gh issue view N` for full context (when network available).

**When shipping:** PR with `Fixes #N` → issue closes → mark TODO `complete` → one line in `ACTIONS.md`.

## Session start

Read only the project guidance relevant to the task:

- Read `TODO.md` when starting backlog/task work.
- For a pending task with an issue link, read the issue (`gh issue view N`) for full context when network is available.
- Read `PRD.md` and `PRD-updated.md` when changing behavior, requirements, or architecture.
- Read `~/.grok/rules/maven.md` when modifying or building Java/Maven code.

Always read this file before editing the repository. Do not load unrelated project documents eagerly.

## Exceptional error handling (mandatory)

This project uses the [exceptional](https://github.com/dempsay/exceptional) library (`org.dempsay.utils:exceptional`). Failures are expressed as `ExceptionalResponse<T>`, not thrown exceptions. Application methods must not declare `throws` or `throw` to callers. See `../exceptional/WhyBeExceptional.md` for rationale. Review rules in `rules/java-exceptional.md` match this contract.

### Required pattern for I/O and external calls

Every service that can fail (network, filesystem, parsing, git, LLM) must follow this shape:

1. **Public methods** — return `ExceptionalResponse<T>` (never `throws`)
2. **Failing work** — wrap in `ExceptionalSupplier.of(() -> { ... }).execute()`, `ExceptionalResource.of(...)`, or `ExceptionalSupport.supply(() -> { ... })` — only JDK I/O that throws unchecked/checked exceptions belongs inside the lambda; do not `throw` for expected validation/git failures inside supply or chain lambdas
3. **Callers** — `.chain()` / `.then()` with `ExceptionalListener`, or `wasError()` / `wasNoError()` at decision points

Canonical references in this repo (copy these, do not invent a new pattern):

| Layer | Example |
|-------|---------|
| Service entry | `GitIngestService.ingest()`, `ModelHealthChecker.check()`, `LlmReviewService.review()` |
| Resource I/O | `RulesEngine` — `ExceptionalResource.of(...)` for rule files |
| CLI orchestration | `DiffCommand` / `RepoCommand` — `.chain()` with `FailureCapture.listener()` |
| Optional fallback | `OllamaModelInspector.resolveContextTokens()` — `wasError()` then default |

```java
public static ExceptionalResponse<HealthReport> check(final ModelConfig model) {
  return ExceptionalSupport.supply(() -> {
    // HTTP, parse — JDK throws inside lambda are captured by exceptional
    return probeHealth(model);
  });
}

public static ExceptionalResponse<List<ChangedFile>> ingestFromDiff(final Path repoRoot) {
  return GitRunner.run(repoRoot, "diff")
      .chain((listener, result) -> {
        if (result.exitCode() != 0) {
          return ExceptionalSupport.fail(listener, new IllegalStateException("git diff failed"));
        }
        return ExceptionalResponse.success(parse(result));
      });
}

public static ExceptionalResponse<HealthReport> checkAndLog(final ModelConfig model) {
  return check(model)
      .chain((listener, report) -> enrich(report), listener);
}

// Graceful degradation at call site (not inside catch)
public static int resolveContextTokens(final ModelConfig model) {
  final ExceptionalResponse<Integer> response = fetchContextTokens(model);
  return response.wasError() ? 0 : response.response();
}
```

At the **application boundary** (`DiffCommand.run()`, `RepoCommand.run()`, etc.), check the final `ExceptionalResponse`, print the captured root cause to stderr, and exit non-zero — without adding `throws` or re-throwing through the stack. Do not surface a generic `"Operation failed"` when the listener captured a real message.

Prefer `ExceptionalResource.of(() -> open(), resource -> use(resource))` over manual `try-with-resources` + catch.

### Out of scope

- **Record compact constructors** — `throw new IllegalArgumentException(...)` in a record compact constructor to enforce invariants is allowed (e.g. `IngestRequest`, `ChangedFile`). Not the same as `throw` inside `.chain()` or `supply()` lambdas.

### Forbidden in `src/main/java`

- **`throws` declarations** on application methods — return `ExceptionalResponse` instead
- **`throw` for expected failure paths** (I/O, network, parse errors, operational validation, git exit codes) — including inside `.chain()` callbacks and `ExceptionalSupport.supply()` lambdas; use `ExceptionalSupport.fail(listener, error)` or `ExceptionalSupport.fail(error)` instead
- **`ExceptionalSupport.response(...)` in production** — tests only; use `.chain()` to compose `ExceptionalResponse` steps
- **`try/catch` for business error handling** — use `ExceptionalResponse` instead
- **Swallowing exceptions** — `catch (...) { return default; }` belongs at the call site via `wasError()`, never inside a catch block
- **`catch (Exception)`** — checkstyle `IllegalCatch` rejects this; do not work around it with broad catches

Do not add new `try/catch` blocks. Legacy catches are being removed; do not extend them.

### Tests

- Use `ExceptionalSupport.response(...)` to unwrap expected successes in tests
- Test failure paths via `response.wasError()` when relevant

### Before committing Java changes

1. `mvn verify` (includes checkstyle)
2. Grep for new throws/catches: `rg 'throws |throw new|catch \(' src/main/java`

## Task acceptance

A task is not complete until:

- `ACTIONS.md` is updated
- New requirements are captured in `PRD-updated.md` when applicable
- `mvn verify` passes
- New Java code follows the exceptional pattern above
- Changes are committed with a useful message
