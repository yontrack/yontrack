# The manifest

The one output of the agent besides its local branches, written to `$SECURITY_FIX_MANIFEST`. The
publishing job (`scripts/security-fix.sh publish-check`, then the pushes, PRs and issues) reads
it, and trusts nothing in it without a check: it re-derives what it can from the findings JSON and
from git, and renders every title and commit subject itself from the structured fields below.

## Schema

```jsonc
{
  "version": 1,
  "base": "<sha>",                     // the commit every unit branches from: the tip of main
  "units": [                           // the branches implemented by this run
    {
      "branch": "security/<ecosystem>-<package>-<target>",
      "status": "new",                 // "new" | "refresh" (an open PR, rebuilt from the base)
      "prNumber": null,                // the open PR of a refresh unit; null for a new one
      "ecosystem": "gradle",           // "gradle" | "npm" | "image" | "code"
      "package": "msgpack-core",       // the name the branch's <package> part is normalised from:
                                       // gradle artifactId or family, npm name, image repository,
                                       // CodeQL rule id
      "fromVersion": "0.9.8",          // installed version or tag; null for code
      "targetVersion": "0.9.11",       // target version or tag; null for code
      "path": null,                    // code only: the file changed, the finding's location
      "findingIds": [101, 102],        // every finding the unit closes, as ids of the findings JSON
      "commit": "<sha>",               // the unit's one commit, whose parent is `base`
      "build": {
        "command": "./gradlew build -x integrationTest -x buildDocs -x :ontrack-web-core:test --parallel --console plain",
        "result": "success",           // always "success": a red unit is dropped to issues
        "durationSeconds": 498
      },
      "body": "…"                      // agent-written Markdown: what changed and why
    }
  ],
  "unchanged": [                       // open security/* PRs still valid, left as they are
    {"branch": "…", "prNumber": 2301, "findingIds": [108]}
  ],
  "skipped": [                         // units covered by an open Dependabot PR
    {"branch": "…", "dependabotPr": 2288, "findingIds": [106]}
  ],
  "waiting": [                         // new units left for a later run
    {"branch": "…", "findingIds": [107], "severity": "HIGH",
     "firstSeen": "2026-11-20T08:00:00", "reason": "cap"}      // "cap" | "time"
  ],
  "obsoletePrs": [                     // open security/* PRs matching no unit any more
    {"branch": "…", "prNumber": 2290,
     "reason": "resolved",             // "resolved" | "superseded" | "dependabot"
     "supersededBy": null}             // the unit's branch when "superseded"
  ],
  "issues": [                          // one per finding, never a PR
    {
      "findingId": 103,
      "kind": "IMAGE",                 // the finding's kind
      "reason": "no-fix",              // "issue-kind" | "no-fix" | "too-invasive" | "base-image"
                                       // | "not-in-repo" | "needs-judgement" | "build-failure"
      "proposedStatement": "…",        // agent-written; only for a finding that stays unfixed
      "proposedExpiresAt": "2027-03-01", // yyyy-mm-dd, at most 90 days ahead; with the statement
      "body": "…"                      // agent-written Markdown: what a human has to decide
    }
  ]
}
```

Every finding id of the input appears exactly once across `units`, `unchanged`, `skipped`,
`waiting` and `issues`. Every array is present, empty when there is nothing in it.

## Rules the publishing job checks

- `branch` of `units`, `unchanged`, `skipped` and `waiting` matches
  `^security/(gradle|npm|image|code)-[a-z0-9][a-z0-9.-]*[a-z0-9]$`, and is the normalisation of
  `ecosystem`, `package` and `targetVersion` (or `f<findingId>` for code) as `SKILL.md` step 3
  defines it.
- `commit` is the only commit of `base..branch`, and touches nothing under `.github/workflows/`
  nor `.trivyignore.yaml`.
- `status: "new"` units are within `SECURITY_FIX_MAX_NEW_UNITS`, and the open `security/*` PRs
  plus the new units within `SECURITY_FIX_MAX_OPEN_PRS`.
- Every finding id exists in the findings JSON.

## Agent-written text

`body` and `proposedStatement` are the only free text. The publisher treats them as untrusted: it
places them in the body of a PR or an issue, under the header it renders itself, and nowhere
else — never in a title, a commit subject, a label or a command. Keep them plain Markdown, no
HTML, no mentions, at most 4000 characters for a `body` and 500 for a statement.

- A unit `body` says what the edit is (the version, where it is declared, the constraint and its
  comment) and anything the reviewer should look at.
- An issue `body` says why no PR was proposed and what a human has to decide: rotate a secret,
  judge a DAST alert, wait for a base image, plan a major upgrade.
- `proposedStatement` follows `.trivyignore.yaml`: why the risk would be acceptable here — not
  reachable, not exploitable in this context, no fix upstream yet. It is a draft for a human, who
  decides and writes the entry.

## Example

Findings JSON (input), with `SECURITY_FIX_MAX_NEW_UNITS=2`:

```json
[
  {"id": 101, "externalId": "CVE-2026-21452", "kind": "IMAGE", "scanner": "trivy", "severity": "CRITICAL",
   "location": "pkg:maven/org.msgpack/msgpack-core", "installedVersion": "0.9.8", "fixedVersion": "0.9.11",
   "firstSeen": "2026-11-01T10:00:00", "url": "https://avd.aquasec.com/nvd/cve-2026-21452", "route": "pr",
   "exposures": [{"branch": "main", "stamp": "SECURITY.IMAGE.BACKEND", "since": "2026-11-01T10:00:00"}]},
  {"id": 102, "externalId": "CVE-2026-30001", "kind": "IMAGE", "scanner": "trivy", "severity": "HIGH",
   "location": "pkg:maven/org.msgpack/msgpack-core", "installedVersion": "0.9.8", "fixedVersion": "0.9.10",
   "firstSeen": "2026-11-03T10:00:00", "url": null, "route": "pr",
   "exposures": [{"branch": "main", "stamp": "SECURITY.IMAGE.BACKEND", "since": "2026-11-03T10:00:00"}]},
  {"id": 103, "externalId": "CVE-2026-40002", "kind": "IMAGE", "scanner": "trivy", "severity": "HIGH",
   "location": "pkg:apk/alpine/busybox", "installedVersion": "1.37.0-r12", "fixedVersion": null,
   "firstSeen": "2026-11-05T10:00:00", "url": null, "route": "pr",
   "exposures": [{"branch": "main", "stamp": "SECURITY.IMAGE.UI", "since": "2026-11-05T10:00:00"}]},
  {"id": 104, "externalId": "js/xss", "kind": "CODE", "scanner": "codeql", "severity": "HIGH",
   "location": "ontrack-web-core/components/common/Markdown.js", "installedVersion": null, "fixedVersion": null,
   "firstSeen": "2026-11-10T10:00:00", "url": null, "route": "pr",
   "exposures": [{"branch": "main", "stamp": "SECURITY.CODE", "since": "2026-11-10T10:00:00"}]},
  {"id": 105, "externalId": "github-pat", "kind": "SECRETS", "scanner": "secret-scanning", "severity": "HIGH",
   "location": "docs/example.md", "installedVersion": null, "fixedVersion": null,
   "firstSeen": "2026-11-12T10:00:00", "url": null, "route": "issue",
   "exposures": [{"branch": "main", "stamp": "SECURITY.SECRETS", "since": "2026-11-12T10:00:00"}]},
  {"id": 106, "externalId": "CVE-2026-50003", "kind": "IMAGE", "scanner": "trivy", "severity": "HIGH",
   "location": "pkg:npm/next", "installedVersion": "16.4.6", "fixedVersion": "16.4.9",
   "firstSeen": "2026-11-15T10:00:00", "url": null, "route": "pr",
   "exposures": [{"branch": "main", "stamp": "SECURITY.IMAGE.UI", "since": "2026-11-15T10:00:00"}]},
  {"id": 107, "externalId": "CVE-2026-60004", "kind": "IMAGE", "scanner": "trivy", "severity": "HIGH",
   "location": "pkg:maven/org.jsoup/jsoup", "installedVersion": "1.23.2", "fixedVersion": "1.23.4",
   "firstSeen": "2026-11-20T08:00:00", "url": null, "route": "pr",
   "exposures": [{"branch": "main", "stamp": "SECURITY.IMAGE.BACKEND", "since": "2026-11-20T08:00:00"}]},
  {"id": 108, "externalId": "CVE-2026-70005", "kind": "IMAGE", "scanner": "trivy", "severity": "HIGH",
   "location": "pkg:npm/dompurify", "installedVersion": "3.4.17", "fixedVersion": "3.4.18",
   "firstSeen": "2026-11-02T10:00:00", "url": null, "route": "pr",
   "exposures": [{"branch": "main", "stamp": "SECURITY.IMAGE.UI", "since": "2026-11-02T10:00:00"}]}
]
```

Open PRs (input):

```json
[
  {"number": 2288, "headRefName": "dependabot/npm_and_yarn/ontrack-web-core/next-16.4.9",
   "author": {"login": "app/dependabot", "is_bot": true}, "title": "Bump next from 16.4.6 to 16.4.9 in /ontrack-web-core"},
  {"number": 2290, "headRefName": "security/gradle-commons-beanutils-1.11.0",
   "author": {"login": "app/yontrack-security-fix", "is_bot": true}, "title": "#2289 Bump commons-beanutils to 1.11.0 (CVE-2025-48734)"},
  {"number": 2301, "headRefName": "security/npm-dompurify-3.4.18",
   "author": {"login": "app/yontrack-security-fix", "is_bot": true}, "title": "#2300 Bump dompurify to 3.4.18 (CVE-2026-70005)"}
]
```

Manifest (output). Room for new units: `min(2, 5 - 1)` = 2, since PR 2290 is obsolete and PR
2301 still counts.

```json
{
  "version": 1,
  "base": "3a5a42b2de713e9ea9128424ddf194de39e6c347",
  "units": [
    {
      "branch": "security/gradle-msgpack-core-0.9.11",
      "status": "new",
      "prNumber": null,
      "ecosystem": "gradle",
      "package": "msgpack-core",
      "fromVersion": "0.9.8",
      "targetVersion": "0.9.11",
      "path": null,
      "findingIds": [101, 102],
      "commit": "0f1e2d3c4b5a69788796a5b4c3d2e1f00f1e2d3c",
      "build": {
        "command": "./gradlew build -x integrationTest -x buildDocs -x :ontrack-web-core:test --parallel --console plain",
        "result": "success",
        "durationSeconds": 498
      },
      "body": "Pins `org.msgpack:msgpack-core` to 0.9.11 in the *Transitive libraries pinned* block of `versionConstraints` (root `build.gradle.kts`). It comes from `influxdb-java` 2.25, which still brings 0.9.8."
    },
    {
      "branch": "security/code-js-xss-f104",
      "status": "new",
      "prNumber": null,
      "ecosystem": "code",
      "package": "js/xss",
      "fromVersion": null,
      "targetVersion": null,
      "path": "ontrack-web-core/components/common/Markdown.js",
      "findingIds": [104],
      "commit": "a1b2c3d4e5f60718293a4b5c6d7e8f9001a2b3c4",
      "build": {
        "command": "./gradlew :ontrack-web-core:webBuild :ontrack-web-core:test --console plain",
        "result": "success",
        "durationSeconds": 212
      },
      "body": "Sanitises the rendered HTML with DOMPurify before it is injected, as the other Markdown renderers of the UI do."
    }
  ],
  "unchanged": [
    {"branch": "security/npm-dompurify-3.4.18", "prNumber": 2301, "findingIds": [108]}
  ],
  "skipped": [
    {"branch": "security/npm-next-16.4.9", "dependabotPr": 2288, "findingIds": [106]}
  ],
  "waiting": [
    {"branch": "security/gradle-jsoup-1.23.4", "findingIds": [107], "severity": "HIGH",
     "firstSeen": "2026-11-20T08:00:00", "reason": "cap"}
  ],
  "obsoletePrs": [
    {"branch": "security/gradle-commons-beanutils-1.11.0", "prNumber": 2290, "reason": "resolved", "supersededBy": null}
  ],
  "issues": [
    {
      "findingId": 103,
      "kind": "IMAGE",
      "reason": "no-fix",
      "proposedStatement": "busybox is part of the Alpine base of the UI image; the Next.js server never invokes it, and no fixed version is published yet",
      "proposedExpiresAt": "2027-03-01",
      "body": "No fixed version of `busybox` is known. The UI image takes Alpine fixes through `apk upgrade` at build time, so the finding clears by itself once Alpine publishes one."
    },
    {
      "findingId": 105,
      "kind": "SECRETS",
      "reason": "issue-kind",
      "proposedStatement": null,
      "proposedExpiresAt": null,
      "body": "A secret is reported in `docs/example.md`. The fix is to revoke and rotate it, then remove it from the file; a PR cannot do the rotation."
    }
  ]
}
```
