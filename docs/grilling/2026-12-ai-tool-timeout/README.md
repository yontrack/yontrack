# Timeout of the AI tool calls — grilling session

Grilling session of 2026-12-24 on the turns of an assistant session left running when a tool call
never returns. The outcome is issue **#2276** for 6.1, whose body is the specification.

## The request

A turn whose tool call never returns keeps its replica holding the session's advisory lock
(`AISE`): the session stays `RUNNING`, and the stale-turn recovery of #2266 deliberately leaves a
locked session alone. The call to the model has a timeout; the tool calls have none.

## Research

- `AIToolExecutor.execute` runs the tool on the thread of the turn, within
  `securityService.asReadOnly` (`AIServiceImpl.runTurn`): the security context is thread-bound.
- The executor never throws for a call — an unknown tool, an invalid input, a tool error, a refused
  write all become `{"error": "..."}` results for the model — except on an interruption, rethrown
  so that the redelivered message resumes the turn.
- `ontrack.config.extension.ai.timeout` (120 s) bounds one call to the model only.
- `graphql_run_query` waits on `ExecutionGraphQlService.execute(...).block()`, without a limit.
- `turn-timeout` (10 min, `AIAssistantStaleTurns`) only ends turns no replica holds the lock for:
  it cannot end a turn stuck in a tool, by design.

## Decisions

| # | Question | Decision |
|---|---|---|
| Q1 | Where the timeout is set | One global property, `ontrack.config.extension.ai.tool-timeout`, seconds when no unit is given, default **30 s**; rejected at startup when zero or negative. No per-tool override. |
| Q2 | What a timed-out call becomes | An ordinary tool result, `{"error": "The tool `x` did not answer within 30 seconds. Call it with a narrower input, or answer without it."}`, fed back to the model: the turn carries on. The caps on tool calls and tokens bound a model retrying. |
| Q3 | How the call is run and stopped | On a virtual thread carrying the read-only security context of the caller; the engine waits with `Future.get(toolTimeout)`, and on timeout cancels with interruption and moves on, without waiting for the tool to stop. A late result is discarded. No per-tool cancellation (`statement_timeout`, `block(Duration)`). |
| Q4 | The engine interrupted while waiting | Unchanged semantics: the tool's future is cancelled, the interruption rethrown, the redelivery resumes the turn and runs the tool again. |
| Q5 | Observability | A `WARN` log (tool, session, timeout); the call still counts in the tool-call meter. No new meter. |
| Q6 | Tests | `*IT`: a blocking test tool with a 1 s timeout through a mock-provider turn (stored error result, turn completed, session not `RUNNING`); a test tool recording the account and the read-only state on the virtual thread; an interruption of the waiting thread rethrown, the tool cancelled. |
| Q7 | Definition of done | `@APIDescription` of the property (generated config docs), a paragraph in `doc/dev-guide/backend/ai-engine.md`. No demo seed — nothing user-visible. No mobile impact — backend only. |
