# Fixing a finding in this repository

How each kind of finding is fixed here, the edit a unit makes, and the local build that proves it.
Read the section of the finding's ecosystem, given by its `location`:

| `kind` | `location` | Section |
|---|---|---|
| `IMAGE` | `pkg:maven/…` | Gradle |
| `IMAGE` | `pkg:npm/…` | npm |
| `IMAGE` | `pkg:apk/…`, `pkg:deb/…`, anything else | Base images |
| `DEPENDENCIES` | `pkg:maven/…` | Gradle |
| `DEPENDENCIES` | `pkg:npm/…` | npm |
| `DEPENDENCIES` | anything else (`pkg:pypi/…`) | an issue, reason `needs-judgement` |
| `CODE` | a file path; `externalId` is the CodeQL rule | Code |

The stamp of the exposure says which image: `SECURITY.IMAGE.BACKEND` is the backend (a Jib image of
`ontrack-ui`), `SECURITY.IMAGE.UI` the Next.js image of `ontrack-web-core`. `SECURITY.DEPENDENCIES`
is the scan of every lockfile of the repository (#2212): such a finding may be a build or test
dependency which no image ships. The edit is the same; where the version sits may differ, as each
section says. A finding both scans see is one finding, of the kind of the scan which reported it
last — whatever its kind, it is fixed the same way.

Issue reasons used below: `too-invasive`, `base-image`, `not-in-repo`, `needs-judgement`.

## Gradle

Versions come from BOMs imported as platforms and from constraints in the root `build.gradle.kts`,
and every configuration is locked in `STRICT` mode (`DEVELOPMENT.md`, *Dependency management* and
*Dependency locking*).

**Where the version comes from** — `pkg:maven/<group>/<artifact>`:

```bash
grep -rh "^<group>:<artifact>:" --include=gradle.lockfile . | sort -u
./gradlew :ontrack-ui:dependencyInsight --configuration runtimeClasspath --dependency <group>:<artifact> --console plain
```

`ontrack-ui`'s `runtimeClasspath` is what the backend image ships. Nothing in the lockfiles →
issue, reason `not-in-repo`.

A `DEPENDENCIES` finding may sit in another module or configuration (a test classpath): run
`dependencyInsight` on the module and configuration of the lockfile line instead. Found only in a
`buildscript-gradle.lockfile` → it is on the classpath of a Gradle plugin, which
`versionConstraints` does not reach → issue, reason `needs-judgement`.

**The edit**, first match wins:

1. The version is declared in this repository — a `*Version` value or an entry of
   `versionConstraints` in the root `build.gradle.kts`, or a module's build file → change it.
2. It comes from a BOM (the Spring Boot one most of the time) or transitively → add a constraint
   in the block of `versionConstraints` headed *Transitive libraries pinned past their managed
   versions*, with a comment in the format of its neighbours:

   ```kotlin
   // - <artifact> (<installed> via <source>): <CVE>, <CVE> (fixed in <target>).
   //   Remove once <source> brings <artifact> >= <target>.
   "<group>:<artifact>:<target>",
   ```

   For a family (artifacts sharing one version, such as `io.netty:*`), add one constraint per
   artifact of the family present in the lockfiles, sharing one `val <family>Version` declared
   next to the other `*Version` values.

A target on another major than the installed one → issue, reason `too-invasive`. So is a Spring
Boot or Kotlin plugin bump: those are Dependabot's groups.

**The lockfiles**, rewritten with the change, never by hand:

```bash
./gradlew resolveAndLockAll --write-locks --console plain
grep -rh "^<group>:<artifact>:" --include=gradle.lockfile . | sort -u   # only <target> left
```

**The build** — the CI build job's command:

```bash
./gradlew build -x integrationTest -x buildDocs -x :ontrack-web-core:test --parallel --console plain
```

The build cache makes the units after the first one faster.

## npm

The UI's dependencies are `ontrack-web-core/package.json`, locked by
`ontrack-web-core/package-lock.json`. Gradle brings the Node and npm versions the build uses.

**Where the version comes from** — `pkg:npm/<name>` (a scope is written `%40scope/name`):

```bash
jq -r --arg n "<name>" '.packages | to_entries[]
  | select(.key | test("(^|/)node_modules/" + $n + "$")) | "\(.key) \(.value.version)"' \
  ontrack-web-core/package-lock.json
```

Absent from the lockfile → the package comes from the base image (Node's own `npm` and its
dependencies, which the UI `Dockerfile` already removes): see *Base images*.

A `DEPENDENCIES` finding may come from `ontrack-web-tests/package-lock.json` (Playwright) as well:
run the `jq` above on it too. The edit, the lockfile and the build are then those of
`ontrack-web-tests` — its `package.json`, `./gradlew :ontrack-web-tests:npmInstall`, and no build
beyond that install, its tests needing a running stack. A package resolved in one lockfile only is
fixed there only.

**The edit**:

1. A direct dependency of `package.json` → raise its version to the target, keeping the style of
   the entry (`^x.y.z` or exact).
2. A transitive one → an entry in `overrides`. Top-level (`"<name>": "<target>"`) when every copy
   in the lockfile is on the same major; nested under its parent (`"<parent>": {"<name>":
   "<target>"}`, like the existing `react-is` ones) when copies on other majors must stay.

A target on another major than the installed one → issue, reason `too-invasive`.

**The lockfile**, rewritten by npm, never by hand:

```bash
./gradlew :ontrack-web-core:npmInstall --console plain
```

Re-run the `jq` above: every copy is at the target or above. `git diff --stat` shows only
`package.json` and `package-lock.json`.

**The build**:

```bash
./gradlew :ontrack-web-core:webBuild :ontrack-web-core:test --console plain
```

## Base images

| Image | Base | Declared in |
|---|---|---|
| Backend | `azul/zulu-openjdk-alpine:25` | `FROM` of `ontrack-ui/src/docker/base/Dockerfile`, which also runs `apk upgrade`; Jib builds on it |
| UI | `node:24-alpine` | `FROM` of `ontrack-web-core/Dockerfile`, which also runs `apk upgrade` |

Both are floating tags of their runtime major, and both images run `apk upgrade` at every CI build:
an Alpine package reaches the image at the next CI build as soon as Alpine publishes its fix, even
before the base image is rebuilt. An OS finding still open is therefore one Alpine has not fixed
yet (check the Alpine package index of the image's release), or one in the JRE or Node runtime
itself, which waits for the base image → issue, reason `base-image`, naming the image and the base.

A base-image unit applies only to a reference pinned to a precise tag or digest, when the
registry's tag list shows a newer tag on the same runtime major: the edit is that reference, the
build is the Gradle build (backend) or the npm build (UI), and the fix branch's own CI scan proves
the image clean. A new runtime major (Java 26, Node 26) → issue, reason `too-invasive`.

## Code

A CodeQL finding gives a rule (`externalId`, such as `js/xss`) and a file (`location`), no line.

**The edit**: in that file only, plus its test where the module has one, the smallest change that
removes what the rule reports — written in the style of the file. Kotlin or Java gets a test in
`*Test.kt` when the logic is testable as a unit.

These go to an issue instead:

- the fix spans other files, or changes behaviour a user would notice → `too-invasive`;
- the rule fires on code that is safe as written (a false positive), or the right fix is unclear →
  `needs-judgement`. Dismissing an alert is a human decision.

**The build**: a file under `ontrack-web-core/` →
`./gradlew :ontrack-web-core:webBuild :ontrack-web-core:test --console plain`; any other file →
`./gradlew :<module>:build --console plain`, `<module>` being the first segment of its path.
