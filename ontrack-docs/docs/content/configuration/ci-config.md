# CI configuration

Jenkins pipelines, GitHub workflows, direct integrations with the CLI can use a `.yontrack/ci.yaml` file for an easy
setup of the Yontrack items based on the available information.

!!! note

    Prior to Yontrack V5, the usual way of feeding data into Yontrack was to use the GraphQL CLI, either directly or via integrations like Jenkins pipeline steps, GitHub actions, CLI, etc.

    This is still possible, but the new "CI configuration" is the recommended way to feed data into Yontrack.

This `.yontrack/ci.yaml` file acts a unique way to configure the elements of your pipeliens into Yontrack, and is
compatible with all the support CI tools.

For example, you can just use one unique endpoint to send a configuration file to Yontrack:

```yaml
version: v1
configuration:
  defaults:
    branch:
      validations:
        BUILD:
          tests: { }
        UI_UNIT:
          tests: { }
        KDSL.ACCEPTANCE:
          tests: { }
        PLAYWRIGHT:
          tests: { }
      promotions:
        BRONZE:
          validations:
            - BUILD
            - UI_UNIT
            - KDSL.ACCEPTANCE
            - PLAYWRIGHT
        RELEASE:
          promotions:
            - BRONZE
          validations:
            - GITHUB.RELEASE
      notificationsConfig:
        notifications:
          - name: On validation error
            events:
              - new_validation_run
            keywords: failed
            channel: slack
            channelConfig:
              channel: '#notifications'
              type: 'ERROR'
            contentTemplate: |
              Build ${build} has failed on ${validationStamp}.
          - name: On BRONZE
            promotion: BRONZE
            events:
              - new_promotion_run
            channel: slack
            channelConfig:
              channel: '#notifications'
              type: 'SUCCESS'
            contentTemplate: |
              Build ${build} has been promoted to ${promotionLevel}.
          - name: On internal release
            promotion: RELEASE
            events:
              - new_promotion_run
            channel: slack
            channelConfig:
              channel: '#internal-releases'
              type: 'SUCCESS'
            contentTemplate: |
              Yontrack ${build} has been released.

              ${promotionRun.changelog?title=true&commitsOption=ALWAYS}
  custom:
    configs:
      - conditions:
          name: branch
          condition: '^release/\d+\.\d+$'
        branch:
          notificationsConfig:
            notifications:
              - name: On RELEASE
                promotion: RELEASE
                events:
                  - new_promotion_run
                channel: slack
                channelConfig:
                  channel: '#releases'
                  type: 'SUCCESS'
                contentTemplate: |
                  Yontrack ${build} has been released.

                  ${promotionRun.changelog?title=true&commitsOption=OPTIONAL}
```

## Integrations

There are several ways to integrate this Yontrack CI Configuration from your tools.

* [GitHub actions](#github-actions)
* [Jenkins pipeline](#jenkins-pipeline)
* [Bitbucket Pipelines](#bitbucket-pipelines)
* [GitLab CI/CD](#gitlab-cicd)
* [Yontrack CLI](#yontrack-cli)
* [Direct GraphQL call](#direct-graphql-call)

### GitHub actions

You can use the [
`nemerosa/ontrack-github-actions-cli-config`](https://github.com/nemerosa/ontrack-github-actions-cli-config) GitHub
action to configure Yontrack from your GitHub workflows:

```yaml
  - name: "Yontrack configuration"
    id: yontrack-config
    uses: nemerosa/ontrack-github-actions-cli-config@v{{ ontrack_github_actions_cli_config_version }}
    env:
      YONTRACK_URL: ${{ '{{' }} vars.YONTRACK_URL {{ '}}' }}
      YONTRACK_TOKEN: ${{ '{{' }} secrets.YONTRACK_TOKEN {{ '}}' }}
    with:
      github-token: ${{ '{{' }} secrets.GITHUB_TOKEN {{ '}}' }}
```

It expects the `.yontrack/ci.yaml` file to be present in the root of the repository.

### Jenkins pipeline

You can use the https://github.com/nemerosa/ontrack-jenkins-cli-pipeline Jenkins pipeline library to configure Yontrack
from your Jenkins pipelines:

```groovy
ontrackCliCIConfig()
```

It expects the `.yontrack/ci.yaml` file to be present in the root of the repository.

### Bitbucket Pipelines

In Bitbucket Pipelines, use the [Yontrack CLI](#yontrack-cli) and pass it the pipeline's `BITBUCKET_*` variables. The
[`bitbucket-pipelines` CI engine](../reference/ci-config/ci-engines/bitbucket-pipelines.md) and the
[`bitbucket-cloud` SCM engine](../reference/ci-config/scm-engines/bitbucket-cloud.md) are then detected automatically:

```yaml
pipelines:
  default:
    - step:
        name: Yontrack configuration
        script:
          # YONTRACK_URL and YONTRACK_TOKEN are defined as repository or workspace variables
          - yontrack ci config --file .yontrack/ci.yaml --env-all BITBUCKET_
```

It expects the `.yontrack/ci.yaml` file to be present in the root of the repository.

### GitLab CI/CD

In GitLab CI/CD, use the [Yontrack CLI](#yontrack-cli) and pass it the pipeline's `CI_*` variables. The
[`gitlab-ci` CI engine](../reference/ci-config/ci-engines/gitlab-ci.md) and the
[`gitlab` SCM engine](../reference/ci-config/scm-engines/gitlab.md) are then detected automatically:

```yaml
yontrack-config:
  stage: setup
  script:
    # YONTRACK_URL and YONTRACK_TOKEN are defined as project or group CI/CD variables
    - yontrack ci config
      --file .yontrack/ci.yaml
      --env GITLAB_CI="$GITLAB_CI" --env CI_PROJECT_URL="$CI_PROJECT_URL" --env CI_PROJECT_PATH="$CI_PROJECT_PATH" --env CI_PROJECT_NAME="$CI_PROJECT_NAME"
      --env CI_COMMIT_SHA="$CI_COMMIT_SHA" --env CI_COMMIT_REF_NAME="$CI_COMMIT_REF_NAME" --env CI_MERGE_REQUEST_IID="$CI_MERGE_REQUEST_IID"
      --env CI_PIPELINE_ID="$CI_PIPELINE_ID" --env CI_PIPELINE_IID="$CI_PIPELINE_IID" --env CI_PIPELINE_URL="$CI_PIPELINE_URL"
```

It expects the `.yontrack/ci.yaml` file to be present in the root of the repository.

!!! warning

    Unlike for Bitbucket Pipelines, do _not_ pass the whole namespace with `--env-all CI_`:
    `CI_REPOSITORY_URL` and `CI_JOB_TOKEN` carry the GitLab job token and are not used by Yontrack.

See [Feeding Yontrack from GitLab CI/CD](../start/feeding/gitlab.md) for a complete pipeline.

### Yontrack CLI

You can use the [Yontrack CLI](https://github.com/nemerosa/ontrack-cli) to configure Yontrack from your CI pipelines:

```shell
yontrack ci config \
  --file .yontrack/ci.yaml \
  --env ... \
  --env ...
```

!!! note

    See [environment variables](#environment-variables) for the list of inputs.

### Direct GraphQL call

Finally, you can always use the GraphQL API to configure Yontrack from your CI pipelines:

```graphql
mutation {
    configureBuild(input: {
        config: "...",
        ci: "",
        scm: "",
        env: [...]
    }) {
        build {
            id
        }
        errors {
            message
        }
    }
}
```

In this mutation's input:

* `config` is the YAML for the CI Configuration
* `ci` is the name of the [CI engine](#ci-engines) to use
* `scm` is the name of the [SCM engine](#scm-engines) to use
* `env` is the list of [environment variables](#environment-variables) to use

## Reference

The minimal CI Configuration file is:

```yaml
version: v1
configuration: { }
```

The following elements will be configured automatically in Yontrack:

* a [project](#project-configuration) will be created based on the detected SCM URL (for example, if the SCM URL is
  `https://github.com/my-org/my-project`, a project named `my-project` will be created and associated with the
  `https://github.com/my-org/my-project` GitHub repository)
* a [branch](#branch-configuration) will be created based on the detected SCM branch (for example, if the SCM branch is
  `release/1.0`, a branch named `release-1.0` will be created and associated with the `release/1.0` SCM branch)
* a [build](#build-configuration) will be created and associated with the detected SCM commit. The name of the build is
  generated using a timestamp. If a `VERSION` [environment variable](#environment-variables) is defined, its value will
  be used as the build release label.
* the project is set up for the **automatic creation of validation stamps and promotion levels**, so that
  the [validations](#validations) and [promotions](#promotions) declared in the CI configuration do not need to be
  predefined beforehand.

!!! note "Auto-creation of validation stamps and promotion levels"

    Concretely, the project gets
    the [auto validation stamps](../generated/properties/property-net.nemerosa.ontrack.extension.general.AutoValidationStampPropertyType.md)
    property with both `autoCreate` and `autoCreateIfNotPredefined` enabled, and
    the [auto promotion levels](../generated/properties/property-net.nemerosa.ontrack.extension.general.AutoPromotionLevelPropertyType.md)
    property with `autoCreate` enabled.

    This is done on **every** run of the CI configuration, so editing these two properties in the UI has no lasting
    effect. To use different values, set them explicitly as
    [project properties](#properties) — they are applied after the automatic setup and therefore take precedence:

    ```yaml
    version: v1
    configuration:
      defaults:
        project:
          properties:
            net.nemerosa.ontrack.extension.general.AutoValidationStampPropertyType:
              autoCreate: true
              autoCreateIfNotPredefined: false
    ```

The `configuration` section can have two sub-sections:

* `defaults` contains the [configurations](#configuration) which are used by default.
* `custom` contains a list of [configurations](#configuration), each of them associated with number
  of [conditions](#conditions). These configurations act as overrides to the `defaults` ones if the conditions are met.

### Configuration

Each configuration contains the following optional elements:

* [`project`](#project-configuration)
* [`branch`](#branch-configuration)
* [`build`](#build-configuration)

#### Project configuration

The `project` configuration is optional.

It may contain the following elements:

* `properties` - list of [properties](#properties) to set for the project
* `name` - if set, overrides the name of the project instead of computing it from the environment
* `scmConfig` - name of the SCM configuration to use for this project instead of computing it from the environment
* `issueServiceIdentifier` - issue service configuration for this project
* `scmIndexationInterval` - SCM indexation interval (in minutes)
* `extensions` - list of [extensions](#extensions) to apply to the project

#### Branch configuration

The `branch` configuration is optional.

It may contain the following elements:

* `properties` - list of [properties](#properties) to set for the branch
* `validations` - list of [validation stamps](#validations) to define for the branch
* `promotions` - list of [promotion levels](#promotions) to define for the branch
* `extensions` - list of [extensions](#extensions) to apply to the branch

##### Validations

The `validations` property is a map of all the [validation stamps](../concepts/model/index.md#validation-stamps) to
define for the branch.

The simplest configuration is to define only a list of names for these validation stamps:

```yaml
branch:
  validations:
    - build: { }
    - ui-unit: { }
    - acceptance: { }
    - ui-acceptance: { }
```

This code would define four validation stamps named `build`, `ui-unit`, `acceptance` and `ui-acceptance`, not typed.

The validation stamps can be typed using their configurations. For example, to make the `build` validation stamp typed
for a test summary:

```yaml
branch:
  validations:
    - build:
        tests:
          warningIfSkipped: true
```

Instead of the fully qualified class name of the [validation stamp type](../concepts/model/index.md#validation-stamp-types),
the following aliases can be used:

| Alias        | Data type                                                     |
|--------------|---------------------------------------------------------------|
| `tests`      | [Test summary](../concepts/model/index.md#test-summary)       |
| `chml`       | [CHML](../concepts/model/index.md#chml)                       |
| `percentage` | [Percentage](../concepts/model/index.md#percentage)           |
| `number`     | [Number](../concepts/model/index.md#number)                   |
| `metrics`    | [Metrics](../concepts/model/index.md#metrics)                 |
| `security-findings` | [Security findings](../integrations/findings/findings.md#the-validation-stamp-type) |
| `on-promotion` | [Validation on promotion](../concepts/model/index.md#validation-on-promotion) |

For example, to fail a validation as soon as at least one secret is detected (`okIfGreater: false` means that the
lower the value, the better):

```yaml
branch:
  validations:
    - SECURITY.SECRETS:
        number:
          failureThreshold: 0
          okIfGreater: false
```

As another example, a security scan which fails on any critical issue and warns on any high one, but lets a warning
through to the [auto promotion](../concepts/model/auto-promotion.md):

```yaml
branch:
  validations:
    - SECURITY.SCAN:
        chml:
          failedLevel: CRITICAL
          failedValue: 1
          warningLevel: HIGH
          warningValue: 1
          warningPassesAutoPromotion: true
```

As a last example, validations granted by the promotions of the builds this build is linked to, in projects `B`
and `C` - the second one through the links qualified with `runtime` only - and an auto promotion depending on them:

```yaml
branch:
  validations:
    - B-SILVER:
        on-promotion:
          project: B
          promotion: SILVER
    - C-SILVER:
        on-promotion:
          project: C
          qualifier: runtime
          promotion: SILVER
  promotions:
    - SILVER:
        validations:
          - unit-tests
          - B-SILVER
          - C-SILVER
```

See [validation on promotion](../concepts/model/index.md#validation-on-promotion) for when these validations are
granted, and failed.

!!! note

    Use the [JSON schema](#json-schema) to see which other types are available.

###### Description and properties of a validation

Besides its data type, a validation accepts two reserved keys: `description`, and `properties`, which sets
[properties](#properties) on the validation stamp, exactly like the `properties` of a branch or a build - including
their aliases, and `null` to delete one.

The `schedule` alias sets the
[validation schedule](../generated/properties/property-net.nemerosa.ontrack.extension.general.ValidationSchedulePropertyType.md)
of a validation which runs on the **build under test**, like a soak test every 15 minutes on the build deployed on
the canary. On the branch page, its cell then counts the earlier warnings and failures, and its hover card shows the
run history and the next expected run. After two missed scheduled runs, it is
[stuck](../concepts/branch-views/index.md#running-waiting-and-stuck-validations). Yontrack does not pick the build: the job
posts each run to the build it tests, and when the runs move to a newer build - a new build promoted to the canary,
say - Yontrack follows them and stops watching the old one.

![The build under test: the soak test runs on #121, then on #124 once promoted to the canary](validation-schedule-build-under-test.svg)

A validation which only runs in a scheduled job, such as a nightly one, on the latest build of the branch at that
time rather than in the pipeline of each build, sets `runsOn: LATEST_BUILD`. The branch page then shows the latest
build as [scheduled](../concepts/branch-views/index.md#validations-which-only-run-on-a-schedule) and the builds the
job skipped as superseded.

![The latest build of the branch: the nightly run validates #122, the latest at 02:00; #120 and #121 are superseded](validation-schedule-latest-build.svg)

`triggerUrl` (a link to the job) and `triggerText` (such as a command) say how to run it by hand, when its result
is needed before the next run. Both are optional and purely informative: the hover card of the validation on the
branch page shows them, as an "Open the job" link and as a command with a copy button.

The schedule is a cron expression: 5 fields (minute, hour, day of month, month, day of week) as in most CI tools,
6 fields (seconds first), or a macro such as `@daily`. It is read with the rules of Spring's cron expressions: one
restricting both the day of the month and the day of the week fires when both match, where Unix cron fires when either
does. It is evaluated in UTC, unless a time zone is given:

```yaml
branch:
  validations:
    soak-test:
      description: Soak test against the canary
      properties:
        schedule: "*/15 * * * *"
    nightly-e2e:
      tests:
        warningIfSkipped: true
      properties:
        schedule:
          cron: "0 2 * * *"
          timeZone: Europe/Brussels
          runsOn: LATEST_BUILD
          triggerText: gh workflow run nightly-e2e.yml
```

###### Explicit timeout of a validation

The `timeout` alias sets the
[validation timeout](../generated/properties/property-net.nemerosa.ontrack.extension.general.ValidationTimeoutPropertyType.md)
of a validation: once [expected](../concepts/branch-views/index.md#running-waiting-and-stuck-validations), it is
stuck when it has not reported after this time, instead of after the limit learned from its history - for a
validation without enough history yet, or whose history misleads. The time is counted from the start when the
pipeline [reported one](../concepts/branch-views/index.md#reporting-a-validation-as-started), from the creation of the
build otherwise, and from the scheduled run for a validation which only runs on a schedule on the latest build.

The timeout is a duration - `45m`, `2h`, `2d`, or ISO 8601 such as `PT1H30M` - rounded up to the minute. A bare number
is a number of **seconds**, as for the other durations of Yontrack: prefer a unit.

```yaml
branch:
  validations:
    integration-tests:
      properties:
        timeout: 90m
    nightly-e2e:
      properties:
        schedule:
          cron: "0 2 * * *"
          runsOn: LATEST_BUILD
        timeout: 3h
```

##### Promotions

The `promotions` property is a map of all the [promotion levels](../concepts/model/index.md#promotion-levels) to define
for the branch.

The simplest configuration is to define only a list of names for these promotion levels:

```yaml
branch:
  promotions:
    - BRONZE: { }
    - SILVER: { }
```

Each promotion level can be associated with a list of validation stamps and/or other promotion levels:

```yaml
branch:
  promotions:
    - BRONZE:
        validations:
          - build
          - ui-unit
    - SILVER:
        validations:
          - acceptance
          - ui-acceptance
        promotions:
          - BRONZE
```

A promotion can also have dependencies. For example:

```yaml
branch:
  promotions:
    - BRONZE:
        validations:
          - build
          - ui-unit
    - SILVER:
        validations:
          - acceptance
          - ui-acceptance
        dependsOn:
          - BRONZE
```

The semantic of `dependsOn` is different from `promotions`:

* `promotions` define the list of other promotions that participate in the auto-promotion of this promotion ("if BRONZE is granted and the listed validations are OK, then SILVER is granted automatically")
* `dependsOn` defines the list of promotions that must be completed before the promotion can be completed ("trying to promote to SILVER without having completed BRONZE" will fail)

###### Auto revocation

By default, a promotion which has been granted stays granted, even if the validations which triggered it later fail. Setting `autoRevoke` to `true` on a promotion revokes it as soon as one of its prerequisites - a required validation stamp or a required promotion - is no longer valid. See [auto promotion](../concepts/model/auto-promotion.md#revoking-a-promotion) for the full behaviour.

```yaml
branch:
  promotions:
    - BRONZE:
        validations:
          - build
        autoRevoke: true
```

!!! warning

    Revoking a promotion **deletes** it, but does not undo its effects: any notification or workflow already triggered by the promotion remains fired.

`autoRevoke` is not set by default, and a layer which does not mention it leaves the value set by the previous layer untouched. It is ignored when the promotion declares neither `validations` nor `promotions`, since there is then no prerequisite to check.

Two behaviours are worth knowing before enabling it:

* deleting a promotion by hand also deletes every downstream promotion which required it and has `autoRevoke` enabled - a prerequisite is no longer valid whoever made it untrue
* adding a new prerequisite which then fails on an already-promoted build revokes that old promotion; nothing happens on the configuration change itself, only when a real failing run appears

Enabling `autoRevoke` does not re-evaluate the builds which are already promoted: revocation is forward-looking.

###### Agents

Setting `agents` to `true` on a promotion sets [*Agents admitted*](../concepts/model/index.md#agents-admitted) on its promotion level: a registered [agent](../agents/index.md) may then promote a build to it, provided its owner may.

```yaml
branch:
  promotions:
    - GOLD:
        agents: true
```

`agents` is not set by default. `true` admits agents, `false` stops admitting them, and leaving it out keeps the setting of the promotion level as it is - set in the UI or through CasC, say. A layer which does not mention it leaves the value set by the previous layer untouched.

###### Fields

A promotion level can define a list of [fields](../concepts/model/promotion-level-fields.md) that must be filled in when a build is promoted. Fields are defined under the `fields` key of a promotion:

```yaml
branch:
  promotions:
    BRONZE:
      validations:
        - build
      fields:
        - name: ticket
          displayName: Ticket
          description: "JIRA ticket reference"
          type: TEXT
          required: true
        - name: env
          displayName: Environment
          type: CHOICE
          options:
            - staging
            - prod
        - name: hotfix
          displayName: Hotfix?
          type: BOOLEAN
```

Each field supports the following properties:

| Property      | Required | Description                                                                 |
|---------------|----------|-----------------------------------------------------------------------------|
| `name`        | Yes      | Technical identifier for the field (unique per promotion level)             |
| `displayName` | Yes      | Human-readable label shown in the UI                                        |
| `description` | No       | Optional description shown as a tooltip                                     |
| `type`        | Yes      | One of `TEXT`, `NUMBER`, `BOOLEAN`, `CHOICE`, `LINK`                        |
| `required`    | No       | Whether the field must be filled in before promoting (default: `false`)     |
| `options`     | No       | List of allowed values — only valid when `type` is `CHOICE`                 |

When the CI config is applied multiple times (e.g. on different branches), fields are merged by their `name`: existing fields are updated, new fields are added, and no fields are removed.

#### Build configuration

The `build` configuration is optional.

It may contain the following elements:

* `properties` - list of [properties](#properties) to set for the build
* `buildName` - overrides the computed build name using a [template](../appendix/templating.md) (
  see [below](#build-name))
* `extensions` - list of [extensions](#extensions) to apply to the build

When using the Bitbucket or GitHub [SCM](#scm-engines), the `GIT_COMMIT` [environment variable](#environment-variables)
is used to set
a [Git Commit property](../generated/properties/property-net.nemerosa.ontrack.extension.git.property.GitCommitPropertyType.md)
on the build.

For the GitHub [CI engine](#ci-engines), the build is linked to the GitHub workflow run.

For the Jenkins [CI engine](#ci-engines), the build is linked to the Jenkins build.

If the `VERSION` [environment variable](#environment-variables) is defined, its value will be used as the build release
label.

##### Build name

By default, the build name is computed using:

```text
{timestamp}-{suffix}
```

where:

* the timestamp is the current UTC timestamp using the `yyyyMMddHHmmss` format
* the suffix depends on the [CI engine](#ci-engines) being used, but is usually the value of the
  `BUILD_NUMBER` [environment variable](#environment-variables) or the `GITHUB_RUN_NUMBER` environment variable in a
  GitHub workflow.

This build name can be overridden using the `buildName` property, which is a [template](../appendix/templating.md) with
only one context, `env`, allowing to access the [environment variables](#environment-variables) defined in the CI
configuration.

For example, if you want to use your custom timestamp format and a build number, you can use:

{% raw %}

```text
buildName: '${#.datetime?format=yyyy-MM-dd-HH-mm-ss}-${env.BUILD_NUMBER}'
```

{% endraw %}

### Conditions

Each custom configuration is associated with a list of conditions. For example:

```yaml
custom:
  configs:
    - conditions:
        - name: branch
          config: 'main'
        - name: environment-regex
          config:
            name: VERSION
            regex: '\d+\.\d+\.\d+'
      branch:
      # Branch configuration
```

In this case, the `branch` configuration will be used to patch the default configuration for any SCM branch matching the
regular expression `main` _and_ having a `VERSION` environment variable with a value matching the regular expression
`\d+\.\d+\.\d+`.

The custom configuration is applied only if **all the conditions**   in the list are met.

If you need some _or_ condition, you can use the [`or`](../generated/ci-config/conditions/or.md) condition.

See the [conditions reference](../generated/ci-config/conditions/index.md) for the list of supported conditions and
their parameters.

#### Merging the configurations

When a custom configuration conditions are met, it is merged with the default configuration.

The rules to merge a custom configuration into a default one are:

* properties, validations and promotions are merged at key level
* properties are merged by property type and the last one wins: a custom `null` cancels a default value, and a custom
  value overrides a default `null` - see [Deleting a property](#deleting-a-property)
* in lists:
    * custom elements not present in the default list are added
    * default elements not present in the custom list are left
    * elements present in both lists are merged. The rules depend on the type of [extension](#extensions)

### CI engines

In the context of the CI Configuration, a CI engine is the client which will call Yontrack to configure the elements
like the project, branch and build.

It's responsible to collect some environment and allow Yontrack to perform its actions.

If a CI engine is not specified, Yontrack will do its best to guess it from the provided environment. Each CI engine has
its own way of checking the environment to see if it matches.

See the [CI engines reference](../reference/ci-config/ci-engines/index.md) for the list of supported CI engines and the
way they work.

!!! note

    If the way you [inject the CI Configuration](#integrations) does not support the detection of the CI engine, you can pass it explicitly using the `ci` parameter. For example with the Yontrack CLI:

    ```bash
    yontrack \
      ... \
      --ci github
    ```

### SCM engines

In the context of the CI Configuration, a SCM engine is responsible for linking the project, branch and build to a SCM
repository.

If a SCM engine is not specified, Yontrack will do its best to guess it from the provided environment. Each SCM engine
has its own way of checking the environment to see if it matches. It usually uses the SCM URL provided by
the [CI engine](#ci-engines).

See the [SCM engines reference](../reference/ci-config/scm-engines/index.md) for the list of supported SCM engines and
the way they work.

!!! note

    If the way you [inject the CI Configuration](#integrations) does not support the detection of the SCM engine, you can pass it explicitly using the `scm` parameter. For example with the Yontrack CLI:

    ```bash
    yontrack \
      ... \
      --scm bitbucket-server
    ```

    The Bitbucket Cloud SCM engine is selected the same way, with `--scm bitbucket-cloud`.

### Including files

It can be very cumbersome to define the whole CI Configuration in a single file.

Most of the [integrations](#integrations) allow to include other files using the `@<file path>` syntax.

For example, given a `.yontrack/branch.yaml` file:

```yaml
validations:
  BUILD:
    tests: { }
  UI_UNIT:
    tests: { }
  KDSL.ACCEPTANCE:
    tests: { }
  PLAYWRIGHT:
    tests: { }
promotions:
  BRONZE:
    validations:
      - BUILD
      - UI_UNIT
      - KDSL.ACCEPTANCE
      - PLAYWRIGHT
  RELEASE:
    promotions:
      - BRONZE
    validations:
      - GITHUB.RELEASE
```

you can include it at the default `branch` configuration level:

```yaml
version: v1
configuration:
  defaults:
    branch: '@branch.yaml'
```

This inclusion trick can be used anywhere in the CI Configuration file.

### Environment variables

Each [CI engine](#ci-engines) is responsible for collecting the environment variables it needs to configure Yontrack.

See the list of [CI engines](../reference/ci-config/ci-engines/index.md) to check what environment variables they
expect.

### Extensions

Extensions are set directly as keys of the `project`, `branch` or `build` configurations, using their ID:

| Extension                                                 | ID                    | Level   |
|-----------------------------------------------------------|-----------------------|---------|
| [Auto-disabling of branches](#auto-disabling-of-branches) | `auto-disabling`      | Project |
| [Environments](#environments)                             | `environments`        | Project |
| [Auto-versioning](#auto-versioning)                       | `autoVersioning`      | Branch  |
| [Notifications](#notifications)                           | `notificationsConfig` | Branch  |
| [Workflows](#workflows)                                   | `workflows`           | Branch  |
| [Auto-versioning check](#auto-versioning-check)           | `autoVersioningCheck` | Build   |

An extension can only be used at the level(s) it supports; using it anywhere else is rejected when the CI configuration
is parsed.

!!! note

    The extensions available on a given Yontrack instance depend on the extensions which are installed and enabled.
    Use the [JSON schema](#json-schema) to see the exact list and the configuration they accept.

#### Auto-disabling of branches

This extension is set at the project level to configure
the [pattern-based auto-disabling](../operations/stale-branches.md#pattern-based-auto-disabling) of the branches of this
project.

Syntax:

```yaml
project:
  auto-disabling:
    patterns: [ list of patterns ]
```

Each pattern has the following optional properties:

| Property   | Description                                                                                                                            |
|------------|----------------------------------------------------------------------------------------------------------------------------------------|
| `includes` | List of regular expressions matched against the **Yontrack branch names**. If empty, all branches match.                               |
| `excludes` | List of regular expressions matched against the **Yontrack branch names**. A branch matching any of them is excluded.                  |
| `mode`     | What to do with the matching branches: `KEEP`, `DISABLE` or `KEEP_LAST`. Defaults to `KEEP`.                                           |
| `keepLast` | With `DISABLE` and `KEEP_LAST`, number of the most recent matching branches (semantic version order) to keep enabled. Defaults to `2`. |

Branches are matched against the patterns in order, and the mode of the first matching pattern is applied.
See [stale branch management](../operations/stale-branches.md#pattern-based-auto-disabling) for the exact semantics of
the modes.

For example, to disable all the `v*` branches but the most recent one:

```yaml
version: v1
configuration:
  defaults:
    project:
      auto-disabling:
        patterns:
          - includes:
              - 'v.*'
            mode: DISABLE
            keepLast: 1
```

!!! note

    Because this is a **project-level** configuration, it is applied again every time the CI configuration runs, from
    any branch. To make sure the policy is set from one authoritative branch only, put it in
    a [custom configuration](#conditions) guarded by a `branch` condition:

    ```yaml
    version: v1
    configuration:
      custom:
        configs:
          - conditions:
              - name: branch
                config: main
            project:
              auto-disabling:
                patterns:
                  - includes:
                      - 'v.*'
                    mode: DISABLE
                    keepLast: 1
    ```

#### Auto-versioning

This extension is set at the branch level to set
its [auto-versioning](../integrations/auto-versioning/auto-versioning.md) configuration.

!!! note

    See the [auto-versioning reference](../integrations/auto-versioning/auto-versioning.md#configuration) for the list of available configurations.

Syntax:

```yaml
branch:
  autoVersioning:
    configurations: [ list of configurations ]
```

For example:

```yaml
branch:
  autoVersioning:
    configurations:
      - sourceProject: yontrack
        sourceBranch: 'release/.*'
        sourcePromotion: RELEASE
        targetPath: versions.properties
        targetProperty: yontrack
```

`sourceBranch` is a regular expression selecting the latest matching branch of the source project. See
[selecting the source branch](../integrations/auto-versioning/auto-versioning.md#selecting-the-source-branch) for the
other available strategies.

If the auto-versioning configuration must not be applied to all branches, you can use the `branchFilter` property to
restrict it to a list of branch names using regular expressions. For example:

```yaml
version: v1
configuration:
  defaults:
    branch:
      autoVersioning:
        branchFilter:
          includes:
            - main
            - 'release/.*'
          excludes:
            - 'release/1\..*'
```

This restricts the auto-versioning configuration to the `main` and `release/*` branches, but not the `release/1.*` ones.

!!! note

    The `branchFilter` regular expressions are matched, in full and ignoring the case, against the **SCM branch name**
    of the branch being configured. When a branch is excluded, any auto-versioning configuration it may already have is
    removed.

#### Auto-versioning check

This extension is set at the build level to check the compliance with the latest versions using
the [auto-versioning check](../integrations/auto-versioning/auto-versioning.md#auto-versioning-checks).

Syntax:

```yaml
build:
  autoVersioningCheck: [ true | false ]
```

For example:

```yaml
build:
  autoVersioningCheck: true
```

When this is set (to `true),
an [auto-versioning check](../integrations/auto-versioning/auto-versioning.md#auto-versioning-checks) will be performed
automatically after the build is created.

#### Environments

This extension is set at the project level to configure [environments](../integrations/environments/environments.md) and slots for this project.

Syntax:

```yaml
project:
  environments:
    environments: [ list of environments ]
    slots: [ list of slots ]
```

Each environment of a slot takes `agentsAdmitted: true` to [admit agents](../integrations/environments/environments.md#agents-admitted) in this slot (`false` by default).

See the [environments reference](../integrations/environments/environments.md#ci-configuration) for some examples.

#### Notifications

This extension is set at the branch level to configure the notifications for this branch.

Syntax:

```yaml
branch:
  notificationsConfig:
    notifications: <list of notifications>
```

Each notification configuration has the following properties:

* `name` - Unique name of the subscription in its scope.
* `promotion` - Targeting a promotion instead of the branch. The promotion must have been configured first.
* `events` - List of [events types](../generated/events/index.md) to subscribe to
* `keywords` - Optional space-separated list of tokens to look for in the events, including
  `actor:agent`, `actor:human` and `agent:<slug>` - see [Keywords](../integrations/notifications/index.md#keywords)
* `channel` - Name of the channel to send the notification to
* `channelConfig` - Configuration of the [channel](../integrations/notifications/index.md)
* `contentTemplate` - Optional template to use for the message

Example:

```yaml
branch:
  notificationsConfig:
    notifications:
      - name: On validation error
        events:
          - new_validation_run
        keywords: failed
        channel: slack
        channelConfig:
          channel: '#notifications'
          type: 'ERROR'
        contentTemplate: |
          Build ${build} has failed on ${validationStamp}.
```

#### Workflows

Whereas workflows can be specified using the [`notificationsConfig`](#notifications) extension, you can also use the
`workflows` extension to define them directly in the CI Configuration, in a more straightforward way.

Syntax:

```yaml
branch:
  workflows:
    <PROMOTION>:
      <workflows>
```

This configuration is used to associate a list of named workflows to some promotions.

Each workflow is defined as [usual](../integrations/workflows/workflows.md).

Example:

```yaml
workflows:
  RELEASE:
    - name: On internal release
      nodes:
        - id: notification
          executorId: notification
          data:
            channel: slack
            channelConfig:
              channel: '#internal-releases'
              type: 'SUCCESS'
            template: |
              Yontrack ${build} has been released.

              ${promotionRun.changelog?title=true&commitsOption=ALWAYS}
        - id: docs.yontrack.com
          executorId: notification
          data:
            channel: github-workflow
            channelConfig:
              config: github.com
              owner: yontrack
              repository: doc.yontrack.com
              workflowId: doc.yml
              reference: main
              callMode: ASYNC
```

### Properties

Arbitrary properties can be set on projects, branches, builds and [validations](#description-and-properties-of-a-validation).

The general syntax is (for example for a build):

```yaml
build:
  properties:
    <fqcn>: <config>
```

where:

* `<fqcn>` is the fully qualified class name of the property type
* `<config>` is the configuration of the property

!!! note

    See the [properties reference](../generated/properties/index.md) for the list of available properties.

Some properties provide aliases to simplify the configuration.

For example:

* `release` for
  the [release property](../generated/properties/property-net.nemerosa.ontrack.extension.general.ReleasePropertyType.md) -
  note that most of the time, you won't need this since it is automatically set when the `VERSION` environment variable
  is defined.
* `useLabel` for
  the [use label property](../generated/properties/property-net.nemerosa.ontrack.extension.general.BuildLinkDisplayPropertyType.md)
* `notGrantedMedals` for
  the [not-granted medals property](../generated/properties/property-net.nemerosa.ontrack.extension.general.NotGrantedMedalsPropertyType.md),
  at project and at branch level - see [Seeing the conditions](../concepts/model/auto-promotion.md#seeing-the-conditions)
* `schedule` for
  the [validation schedule property](../generated/properties/property-net.nemerosa.ontrack.extension.general.ValidationSchedulePropertyType.md),
  on validations - see [Description and properties of a validation](#description-and-properties-of-a-validation)
* `timeout` for
  the [validation timeout property](../generated/properties/property-net.nemerosa.ontrack.extension.general.ValidationTimeoutPropertyType.md),
  on validations - see [Explicit timeout of a validation](#explicit-timeout-of-a-validation)

For example, for a project:

```yaml
project:
  properties:
    useLabel: false
```

A level can set several properties:

```yaml
project:
  properties:
    useLabel: false
    notGrantedMedals: true
branch:
  properties:
    notGrantedMedals: false
```

!!! note

    You can use the [JSON schema](#json-schema) to see which other properties are available and what is their configuration.

#### Deleting a property

A property is deleted explicitly, with a `null` value, by its alias or by its class name:

```yaml
branch:
  properties:
    notGrantedMedals: null
```

Each key of a `properties` block is in one of three states:

| In the YAML      | On every CI run                  | UI and API edits |
|------------------|----------------------------------|------------------|
| Key with a value | CI sets the value                | Overwritten      |
| Key with `null`  | CI keeps the property absent     | Deleted          |
| No key           | CI leaves the property untouched | Kept             |

So removing a key from the YAML does not remove the property. The last value stays on the entity until a `null` is set
in the YAML, or until the property is deleted in the UI or through the API. To clear a property which is not wanted any
more, add its key with `null` and run the CI once.

This works the same at project, branch and build level, in `defaults` and in `custom`. On a build, it only matters when
a stable [build name](#build-name) runs again on an existing build.

A `null` left in the YAML is harmless: when the property is absent, nothing happens and no event is posted. A `null` on
an unknown property type or alias fails, as a value does.

!!! warning "An empty key is a `null`"

    In YAML, `null`, `~` and an empty `key:` are the same value, and all three delete the property. A key whose value
    was forgotten deletes the property instead of being ignored. Their quoted forms, `"~"` and `""`, delete it as well.

!!! warning "Properties set by the engines"

    A `null` also applies to what the SCM engine or the auto-validation extension has just set: it deletes it on every
    run, and this may break the steps which come later. The other way around, a [CI Config extension](#extensions) which
    runs after the properties sets its property again, whatever the `null`. So does the `VERSION` environment variable
    for the `release` property of a build: it is set again at the end of the run, so that `release: null` only keeps the
    release absent when no `VERSION` is defined.

## JSON schema

The JSON Schema for the CI Configuration is available in the UI in the user menu, under _User information_ > _Resources_
in the _JSON schemas_ section:

![CI Config JSON Schema](ci-config-json-schema.png)

Once downloaded, you can use it to validate your CI Configuration files. See
the [appendixes](../appendix/json-schemas.md) to learn more about using JSON schemas for edition and validation.

## Metrics

Yontrack exports some [operational metrics](../operations/metrics.md) about the CI config injection.

See the [reference](../generated/metrics/net.nemerosa.ontrack.extension.config.ci.CIConfigMetrics.md) for the list of
these metrics.
