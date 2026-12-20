# Licensing

From version 6.0.5, Yontrack is commercial software: its use is governed by the
[Yontrack Licence Terms](https://yontrack.com/conditions/yontrack-licence-terms-261124.pdf), which
the `LICENSE` file of the repository and of the images points to. Versions up to 6.0.4 were
published under the MIT License, which still applies to them.

The license of an instance is given by its **license key**. A few features are **licensed
features**, each identified by an ID, which the license key enables or not; the other features do
not depend on the key. A development instance - the `dev` profile - enables the licensed features
only with a development key, which a production instance refuses.

The page *License* of the user menu shows the license of the instance and, for each licensed
feature, whether it is enabled. Through the API, the same is in `licenseInfo` in GraphQL:

```graphql
{
  licenseInfo {
    license {
      licensedFeatures {
        id
        name
        enabled
      }
    }
  }
}
```

## Free licence key

Yontrack does not start without a licence key. The free edition - up to 10 projects, no licensed
features - needs a personal key, a **free licence key**:

* request it with your email address at <https://yontrack.com/free>;
* it is valid at most 2 months, and renewable on request - ask for a new one before it ends.

The key is given to Yontrack through the `ONTRACK_CONFIG_LICENSE_KEY` environment variable (the
`ontrack.config.license.key` property). The Docker Compose file of the repository,
`compose/docker-compose.yml`, ships no key and refuses to start without this variable:

```bash
ONTRACK_CONFIG_LICENSE_KEY=<key> docker compose up -d
```

An instance started without a key stops at once, and its log says where to get one.

## Licensed features

| ID                                  | Name                                | What it gates |
|-------------------------------------|-------------------------------------|---------------|
| `extension.environments`            | Environments & deployment pipelines | The [environments](../integrations/environments/environments.md), their slots and deployments. |
| `extension.findings.native-formats` | Native scanner formats              | Reading the native scanner formats — SARIF, Trivy JSON — of the [findings](../integrations/findings/findings.md). The findings themselves and their neutral format are not licensed. |
| `extension.scorecard`               | Delivery scorecard                  | The [estates](../scorecard/estates.md) and the readings of the projects in them. The [scorecard](../scorecard/scorecard.md) of a project on its own is not licensed. |
| `extension.audit-trail`             | Audit trail                         | Writing the [audit trail](../audit-trail/index.md) of the builds, and their evidence. A trail already written stays readable. |
| `extension.agents`                  | Agent governance                    | The rulings on [agents](#agent-governance) and their activity. Recording them is not licensed. |
| `extension.ai`                      | AI assistant                        | The [AI assistant](../ai-assistant/index.md), which calls a model through the provider set by the deployer (`ontrack.config.extension.ai.*`, off by default). What it helps to author works without it. |

## Agent governance

The free product **records** agents in full and holds them to the same gates as everyone else:
registered [agents](../agents/index.md) and their tokens, the agent and its session on the record,
the agent policy and the *Agents admitted* setting of the promotion levels and slots, the
[assisted change](../agents/index.md#assisted-builds) of the builds and the `build_assisted` event,
and the readiness of a build. None of this needs a license.

*Agent governance* (`extension.agents`) gates **ruling on** agents, and following what they do:

* [Assisted builds require](../concepts/model/index.md#assisted-builds-require) — the promotion
  condition "if the build is assisted, these validation stamps must pass first".
* [Evidence from non-agents only](../concepts/model/index.md#evidence-from-non-agents-only) — the
  validation stamp restriction "evidence on this stamp must come from a non-agent actor".
* [Agent activity](../agents/index.md#agent-activity) — what an agent did over the last days, for
  its owner and the administrators.
* [Agent activity across the projects](../agents/index.md#agent-activity-across-the-projects) — the
  *Agent activity* dashboard widget and the *Latest agent actions* page, for any user, on the projects
  they can see.

Without the license, these rulings are kept, visible and editable, but **do nothing**: an assisted
build is promoted as any other, an agent records evidence on any stamp. They apply again as soon as the license allows them.

The activity of the agents is not shown without the license: the *Activity* tab of an agent, the
*Agent activity* widget and the *Latest agent actions* page say that the license is needed, the
*Latest agent actions* entry is not in the menu, and the API refuses the reads. What the agents do is still recorded, and comes back in the activity with the
license.
