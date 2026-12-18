# Developer Guide for Ontrack

> WORK IN PROGRESS. JUST GETTING STARTED.

* General
  * [Backend](backend/README.md)
  * [UI](ui/README.md)
* Components
  * [Model](components/core/README.md) - core model of Ontrack
  * [Properties](components/properties/README.md)
  * [Database migrations](database-migrations.md) - expand at startup, contract after the rollout: where each statement goes, the rules test and its allow-list
  * [Search indexers](search-indexer.md) - describing the search documents of a search result type
  * [Search performance test](search-perf-test.md) - `./gradlew searchPerfTest`: EXPLAIN assertions, p95 latencies and rebuild time on a large dataset
* Delivery
  * [Test coverage](coverage.md) - what the COVERAGE.* figures measure, and how to get them locally
  * [Evidence of the CI stamps](ci-evidence.md) - what each test and scan stamp attaches, the renderer, and what happens when evidence goes wrong
  * [Dependency resolution in CI](ci-dependency-resolution.md) - only `build` writes the Gradle cache, getting a configuration into it, and Gradle's retry on a Maven Central 429
  * [Issues marked ready by CI](ci-issues-ready.md) - the last job of a green `main` run moves its issues to `status:ready` and closes them
  * [Third-party notices](third-party-notices.md) - the `THIRD-PARTY-NOTICES.txt` of the backend and UI images, and what to do when a license text is missing
  * [Demo seed and reset](demo-seed.md) - resetting the demo environment through the Yontrack API
  * [Demo smoke test](demo-smoke.md) - verifying the demo deployment and reporting DEMO.SMOKE
  * [Demo screenshots](demo-screenshots.md) - capturing the release-notes images from the demo
  * [Documentation artefact](docs-artifact.md) - building the docs on every run and carrying them to the release
  * [Releasing](release.md) - GOLD publishes, RELEASE records that it did
  * [Patch releases](patch-release.md) - fixing the previous minor from a release/X.Y branch
  * [Minor cutover](minor-cutover.md) - moving main to the next minor and retiring the old release branch
  * [Next-major branch](major-branch.md) - developing the next major on a `v<N>` branch, what the pipeline does differently there, and the cutover
* Security
  * [Passive DAST scan](dast.md) - scanning the running demo with OWASP ZAP, reporting SECURITY.DAST
  * [Findings ingestion performance](findings-ingestion.md) - watching the synchronous door, and when to move parsing to a queue
* Workflows
  * [Claude Pick Workflow](claude-pick-workflow.md) - Let Claude autonomously pick and implement issues
