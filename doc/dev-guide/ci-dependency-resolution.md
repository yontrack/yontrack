# Dependency resolution in CI

Maven Central sometimes answers HTTP 429 (too many requests) to GitHub-hosted runners. A job that
has to download an artifact while that is happening fails before any test runs, and a re-run passes.
This page covers how CI avoids asking Central at all, and what happens when it still has to (#2224).

## Only `build` writes the Gradle cache

Every job restores the Gradle User Home through `gradle/actions/setup-gradle`. **Only the `build`
job saves it**, and only on `main`, `release/*` and `v<N>` (#1870; the `setup` job computes
`gradle_cache_read_only`). Every other job sets `cache-read-only: true` and restores `build`'s entries,
including the dependency entry `gradle-dependencies-v2-<hash>`.

Two consequences:

- An artifact reaches the cache only if **`build` itself resolves it**. setup-gradle's
  `cache-cleanup` deletes from the Gradle User Home whatever the `build` job did not use before saving,
  so resolving something in another job, or "warming" the cache in a separate step, does not stick.
- An artifact that only other jobs resolve is downloaded from Central **by every such job, on every
  run**, and often by several jobs at once, which is what triggers the 429.

## Putting a configuration into the cache

When a job other than `build` needs a configuration that `build` never resolves, give it a task that
resolves its files and does nothing else, and add that task to the `build` job's Gradle command in
`.github/workflows/ci.yml`. Keep it out of the `build` lifecycle, so that local builds don't pay for
it.

The example is `:ontrack-kdsl-acceptance:resolveCoverageTools`
(`ontrack-kdsl-acceptance/build.gradle.kts`). It resolves `jacocoAgentRuntime` and `jacocoCli`, the
JaCoCo agent and command line tool. The `kdsl` and `ui-tests` jobs use them in `coverageAgentJar` and
the `*CoverageDump` tasks, and until #2224 they downloaded them from Central eight times a run.

To check that it worked, look at the `build` job's post step: a change in the set of resolved
dependencies saves a new `gradle-dependencies-v2-*` entry, and the reader jobs restore it. Gradle
logs downloads only at `--info` level, so a green `--console plain` log cannot show that nothing was
downloaded. Run the reader's task once with `--info` and check for `Download https://repo.maven.apache.org`
lines.

## Retrying a 429

Gradle already treats a 429 (and a 408, and every 5xx) as transient. On its own it makes
**3 attempts, 1 s then 2 s apart**, and does not read `Retry-After` (gradle/gradle#39083, closed as
not planned). If the last attempt fails too, Gradle **disables the repository for the rest of the
build**, and every later request to it fails at once. The retries are logged at debug level only.

`ci.yml` stretches this through the workflow-level `GRADLE_OPTS`, so every job that runs Gradle gets
it:

| System property                                  | Gradle default | CI  |
|--------------------------------------------------|----------------|-----|
| `org.gradle.internal.repository.max.tentatives`  | 3              | 6   |
| `org.gradle.internal.repository.initial.backoff` | 1000 (ms)      | 2000 |

`max.tentatives` counts the first attempt too, and the wait doubles after each attempt: 2, 4, 8, 16
and 32 s, about a minute in all. Gradle reads both with `Integer.getInteger` in
`ErrorHandlingModuleComponentRepository`, in the daemon. The client passes its system properties to
the daemon, so `GRADLE_OPTS` reaches it.

Both properties are **internal to Gradle and unsupported**. A Gradle version that renames or drops
them ignores them silently, and CI falls back to the defaults above. **Check them on every Gradle
upgrade**, in the `ErrorHandlingModuleComponentRepository` of the new version's tag. They are
deliberately not in `gradle.properties`: a local build has a warm cache and no reason to wait a
minute on a failing repository.

A 403 is not retried at all. Maven Central sometimes blocks with a 403 rather than a 429.

## The next step: a mirror

What is above reduces how often CI asks Central, and absorbs a short rate limit. It does not remove
the dependency on Central's limits. That would take a mirror or pull-through proxy of Maven Central
(and of the Gradle Plugin Portal), declared first in the repositories of `build.gradle.kts`,
`buildSrc/build.gradle.kts` and a `pluginManagement` block in `settings.gradle.kts`.

It becomes a **prerequisite** if CI moves to self-hosted runners that start with a cold cache:
every job would then download the whole dependency set from Central.
