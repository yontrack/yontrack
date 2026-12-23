# Notifications

Yontrack has the possibility to send notifications to different [backends](../../generated/notifications/index.md) like webhooks, email, Slack messages, etc.

A notification is the association between an _event_ occurring on an _entity_ and sent to a given _channel_ using some _configuration_.

For example, a notification can be:

* event: a build has been promoted
* entity: the build, the promotion level
* channel: email
* channel configuration: the subject & the email addresses
* an optional custom template

In this example, the body of the email would be a text like "Build B of branch R in project P has been promoted to BRONZE", which various links to Yontrack.

!!! note
    
    By default, the notifications use the [default templates](../../generated/events/index.md) of the events but a [custom template](../../appendix/templating.md) can be provided.

Administrators of Yontrack can create and configure the different [backends](../../generated/notifications/index.md).

Subscriptions can be either [local](#local-subscriptions) (subscribing to the events on a given branch) or [global](#global-subscriptions) (subscribing to the events in all Yontrack, regardless of the entity).

## Notification backends

See the [appendixes](../../generated/notifications/index.md) for a complete list of the existing notification backends and their configurations.

## Subscriptions

Subscriptions can be done at entity level (project, branch, promotion, etc.) or globally.

### Local subscriptions

On an entity page (like the page for a project, a branch, etc.), go to the _Tools_ menu and select _Subscriptions_:

![Subscription menu](subscriptions-menu.png)

On the following screen, you can manage the list of subscriptions at this entity level.

![List of subscriptions](subscriptions-list.png)

To create a subscription, select the _New subscription_ command and enter the fields for the subscription:

![New subscription](subscription-new.png)

* name - name of the subscription, required and unique for the entity (or among the global subscriptions)
* events - list of [events](../../generated/events/index.md) to listen to
* keywords - space-separated list of words which will be used to restrict the events being listened to.
  See [Keywords](#keywords)
* channel - destination for the notification.
  Depending on the channel being selected, additional fields are needed (for example, for a Slack notification, the Slack channel is required)
* custom template - if provided, it'll override the default template associated with the event. See the [templating](../../appendix/templating.md) section for its syntax.

In the subscription list, you can delete existing subscriptions.

### Keywords

The keywords of a subscription restrict the events it listens to. They are separated by spaces,
case-insensitive, and **all** of them must match the event:

* a plain keyword, like `GOLD` or `main`, must be the name of one of the entities of the event (its
  branch, its promotion level, ...) or one of its values
* three prefixed keywords select the events on their **actor**, the one who did what the event
  records. They are read from the actor of the event, never from its entities or values:

| Keyword                                 | Matches the events done...                          |
|-----------------------------------------|-----------------------------------------------------|
| `actor:agent`                           | by an [agent](../../agents/index.md)                |
| `actor:human`                           | by a person - that is, not by an agent              |
| `agent:<slug>[agent]` or `agent:<slug>` | by this agent, like `agent:claude[agent]` or `agent:claude` |

For example, `actor:agent GOLD` on the `new_promotion_run` event notifies when an agent promotes a
build to `GOLD`, and `actor:human` on the `slot-pipeline-deployed` event notifies when a person
marks a deployment as done.

[Workflows](../workflows/workflows.md) triggered by a subscription are filtered the same way, through
the keywords of their subscription.

## Global subscriptions

The management of the global subscriptions is exactly the same as for the [local ones](#local-subscriptions), but for the fact that the global subscriptions are accessible through the _Global subscriptions_ menu.

!!! note

    Global subscriptions can be configured using [CasC](../../configuration/casc.md), each with its
    required `name`. For example:
    
    ```yaml
    ontrack:
      extensions:
        notifications:
            global-subscriptions:
              - name: On Gold
                events:
                  - new_promotion_run
                keywords: "GOLD main"
                channel: slack
                channelConfig:
                  channel: "#my-channel"
                contentTemplate: |
                  Promoted to ${promotionLevel}.
    ```

## Recordings

For audit and troubleshooting purposes, all notifications are recorded and administrators can have access to them using the _Notification records_ user menu:

![Notification records](notification-records.png)

Each recording has the following columns:

* timestamp (UTC) - when was the notification actually sent
* channel - which channel was used by the notification
* link - link or button to access more information about the notification outcome
* source - source of the notification (like a subscription)
* result - outcome of the notification
* event - event that triggered the notification
* entity - entity linked to the notification

By clicking on the :material-plus: icon on the left, you can see more details about the notification:

![Notification record details](notification-record-details.png)

Finally, the administrator can filter recordings on their results or channels.

!!! note

    A notification may be sent twice when Yontrack stops (for example during an upgrade) after it has sent the notification but before it has recorded it: the notification is then processed again on restart.

## Waiting in the background

Some notifications wait for an outcome: the [`http`](http.md) channel when it waits for a condition, and
the `SYNC` call mode of the [Jenkins](jenkins.md), [GitHub workflow](github-workflow.md),
[GitLab pipeline](gitlab-pipeline.md) and [Bitbucket pipeline](bitbucket-pipelines.md) channels.

Such a notification sends its initial request **once**, and then finishes in the background:

* its record shows `ASYNC` while it waits, and its output is updated after every poll;
* each poll is one message on a queue of its own, so that a wait holds no resource between two polls and
  never delays the other notifications;
* a restart of Yontrack does not interrupt the wait, and does not send the initial request again: the
  polls go on where they stopped;
* still pending at its timeout, the notification is an error: "timed out after N s".

The polls happen at the interval of the channel, give or take 5 seconds.

A wait whose polls were lost - for example when the queues of RabbitMQ were purged - is ended by a
background job: 5 minutes after its timeout, the notification is an error "Abandoned: no poll before the
deadline.". Disabling or deleting the subscription does not stop a wait which has started.

The number of queues of the polls is set by the
`ontrack.config.extension.notifications.processing.queue.polling-queues` property, 5 by default.

!!! note

    Yontrack stopping in the second where the initial request is sent can still send it again on restart,
    as for any other notification (see the note in [Recordings](#recordings)).

## Examples

This section shows a number of custom templates for some events

### Changelog on promotion

To send a changelog on a promotion, subscribe to the [`new_promotion_run`](../../generated/events/event-new_promotion_run.md) event:

```text
Change log:

${promotionRun.changelog}
```

If the project builds have linked to a `dependency` project's builds, it may be interesting to follow the links recursively:

```text
Change log for ${build.release}:

${promotionRun.changelog}

Change log for the dependency:

${promotionRun.changelog?project=dependency}
```

## Notification backends

!!! note

    The whole list of notification backends is available in the [references](../../generated/notifications/index.md). You'll find below some detail about the most common ones.

* [GitHub workflows](github-workflow.md) - triggering a GitHub Actions workflow
* [Jenkins](jenkins.md) - triggering a Jenkins job
* [Ontrack validation](ontrack-validation.md) - forwarding a validation, and its status, to another build
* [Yontrack dependencies promotion](yontrack-dependencies-promotion.md) - promoting the builds linked from a build

## Notification metrics

See the [reference](../../generated/metrics/net.nemerosa.ontrack.extension.notifications.metrics.NotificationsMetrics.md)