# Findings: an optional component of the scan

Outcome of the grilling session of 2026-12-26. This file records the decisions and why they were
taken. The implementable spec is the body of
[#2302](https://github.com/yontrack/yontrack/issues/2302).

## Where we start from

- A finding is identified by `(project, scanner, externalId, location)`. A purl location carries no
  path, so the same CVE in the same package of a frontend and of a backend is one finding.
- Users want to pin the part of the project — `frontend`, `backend`, any free name — where a finding
  was found, and filter on it.
- **Only some scanning jobs will send a component.** An untagged scan stays the norm.

## Research: SARIF has no "component"

SARIF 2.1.0 has no first-class notion of a component of the scanned product. "Component" in the
spec is always the tool's (`toolComponent`: the driver, its extensions, taxonomies).

| SARIF construct                     | Fit     | Why                                                                                                                      |
|-------------------------------------|---------|--------------------------------------------------------------------------------------------------------------------------|
| `run.automationDetails.id` (§3.17)  | partial | Hierarchical run id. GitHub reads everything before the last `/` as the *category*, to split analyses. A convention only, which also carries other things (CodeQL's `/language:java`) |
| `properties` bag (§3.8)             | partial | The only extension point, free-form. Our SARIF export already writes `properties.yontrack.*`                             |
| `versionControlProvenance` (§3.23)  | partial | One repository, not a part of a monorepo                                                                                 |
| `uriBaseId` / `originalUriBaseIds`  | partial | Path anchors only                                                                                                        |
| `logicalLocations` (§3.33)          | no      | Code constructs: function, namespace, module…                                                                            |
| `tags` (§3.8.2)                     | no      | SHOULD NOT be used to classify a result                                                                                  |

Trivy's `Results[].Target` is the scanned unit (an image, a lockfile), not a part of the product.

## Decisions

1. **The component is not part of the identity of a finding.** It is an attribute of the scan,
   stored on each observation. With the component in the identity, a job starting to send one would
   resolve (`ABSENT`) and reopen every one of its findings: remediation time, history and "new"
   counts would churn for a relabelling. Little is lost: components are usually scanned by distinct
   jobs, hence distinct stamps, and the exposure is already per `(finding, branch, stamp)`, so a fix
   in one component already resolves its own exposure.
2. **One component per scan** — the mutation argument, else the report-level field of the neutral
   format, else none. No per-entry component: one observation of a finding per run
   (`FINDING_OBSERVATIONS_UQ_RUN_FINDING`) could not hold the same CVE in two components of one
   report. A monorepo report wanting components is posted once per component.
3. **SARIF: `run.properties.yontrack.component` only**, runs disagreeing being rejected as for the
   scanner. The GitHub category is not read: what tools put in `automationDetails.id` varies. Trivy
   takes the argument only.
4. **A free string**, trimmed, case kept, at most 100 characters, blank meaning untagged. No list of
   allowed components per project.
5. **Filter**: `component: X` matches a finding observed at least once by a scan tagged `X` (for a
   build, by its own scans); *No component* matches a finding never observed by a tagged scan. The
   select is hidden on a project with no tagged scan, so nothing changes for the projects which never
   send a component.
6. **Export**: every format carries the components — SARIF `result.properties.yontrack.components`,
   a CSV `components` column, an HTML *Components* column — the same set as the table exported.
7. **Display**: a *Components* column in the findings tables, the component of each observation on
   the finding page and of the latest scan of each lane, the component in the validation run data.
   No component filter on the cross-project fan-out page: component names are local to a project.
8. **Out of scope**: scorecard and estates per component, widgets, search, notification templating,
   a component in the identity, a per-entry component.
9. **Demo**: one demo project tags its scans `frontend` and `backend`; the others stay untagged.
   **Mobile**: no impact, the mobile UI has no findings.
