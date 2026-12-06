# Migration from V4

This guide covers the migration of an existing installation from Yontrack V4 to V5.

## Helm chart changes

The [Yontrack Helm chart](https://github.com/yontrack/yontrack-chart) version must be at least
[`5.0.x`](https://github.com/yontrack/yontrack-chart/releases).

Notable changes:

* the license key must now be at `ontrack.config.license.key`
* [ingress configuration](https://github.com/yontrack/yontrack-chart/releases) has been simplified

## Migration of authentication

> Note that Yontrack V5 does not support multiple authentication providers.

### Yontrack built-in users to Keycloak

The migration of built-in users to Keycloak is not supported out of the box.

> Please contact the support if you need assistance on this topic.

### LDAP to Keycloak LDAP delegation

> Please contact the support if you need assistance on this topic.

In a nutshell, the LDAP settings must be removed and converted as Helm values.

The authentication to the LDAP is managed by Keycloak and Yontrack uses Keycloak
as an OIDC proxy:

```
Yontrack -(oidc)-> Keycloak -(ldap)-> LDAP
```

See the documentation of the [Yontrack chart](https://github.com/yontrack/yontrack-chart) for the LDAP configuration.

### OIDC

#### Okta

Given the following OIDC configuration as code:

```yaml
ontrack:
  config:
    oidc:
      - id: "okta"
        name: "Okta"
        description: "Okta"
        issuerId: "https://****/oauth2/default"
        clientId: "****"
        clientSecret: "****"
        groupFilter: "ontrack-.*"
        forceHttps: true
        disabled: false
        groupClaim: null
```

You must remove this configuration from any Casc.

You need to use the following Helm values:

```yaml
auth:
  kind: oidc
  oidc:
    enabled: true
    # Display name for your IdP (used for the login page)
    name: Okta
    # OIDC issuer URL
    issuer: <same as in the old issuerId field>
    # Credentials used to contact the OIDC provider
    credentials:
      # Either stored in a secret (recommended)
      secret:
        # Using a secret
        enabled: true
        # The secret is expected to have the following keys: clientId & clientSecret
        secretName: <secret name>
  # Okta specifics: the JWT emitted by this IdP is not fully OIDC compliant
  jwt:
    # The `typ` attribute emitted by Okta does is not the expected "JWT" value
    typ: application/okta-internal-at+jwt
    # The email in the access token is contained in the `sub` claim
    claims:
      email: sub
```

> The use of an external secret backed by a secret manager is highly recommended. 
> See the chart documentation for more details.

If you were using the groups settings in your OIDC provider definition, you now need to define it using the
`ONTRACK_CONFIG_SECURITY_AUTHORIZATION_JWT_CLAIMS_GROUPS` environment variables

### Several authentication providers

If your Yontrack instance was using several authentication providers (for example, an LDAP and an OIDC one), you’ll need
to configure Keycloak to federate your providers and connect Yontrack to Keycloak (which is the default).

> Please contact the support if you need assistance on this topic.

### Migration of users and groups

⚠️ Some precautions are required before performing the migration when it comes
to users and groups.

The following migration is done automatically when upgrading from V4 to V5:

* the default admin user is deleted
* passwords are deleted (for built-in users)
* account _names_ are removed and only the _emails_ are kept
  * in case of email duplicates, the most recent one is kept

Emails become the unique identifiers for users.

When upgrading from V4 to V5, Yontrack will look for a specific user using their email
and set it as the default admin user. Settings to consider are (in the chart:

```yaml
auth:
  # -- Configuration of the initial administrator
  admin:
    # -- Their email
    email: "admin@ontrack.local"
    # -- Their full name (if not provided)
    fullName: "Administrator"
    # -- Force the creation/update of the administrator user even if it already exists
    force: false
```

Identify the email which must be used as the administrator and update the chart accordingly using the `auth.admin.email` value.

Optionally use the `auth.admin.fullName` value to reset the full name of the administrator.

By default, if this user is already existing, it will be kept. This can lead, in
some cases, to a situation where no administrator is left.

To force the creation of an administrator user based on this email, set the
`auth.admin.force` value to `true`.

> In case you don't use the Helm chart, you can use the following environment
> variables to configure the administrator:
>
> * `ONTRACK_CONFIG_SECURITY_AUTHORIZATION_ADMIN_EMAIL`
> * `ONTRACK_CONFIG_SECURITY_AUTHORIZATION_ADMIN_FULLNAME`
> * `ONTRACK_CONFIG_SECURITY_AUTHORIZATION_ADMIN_FORCE`

#### Preparing the migration

Before performing the migration, you can check what will be the state of your users in V5 and in particular check if you need to pay attention to the administrator user.

First, make sure you upgrade your V4 instance to at least `4.13.26`.

Create or reuse an API token for an administrator user.

Run the following command:

```shell
curl -H "X-Ontrack-Token: <token>" https://<ontrack>/rest/migration/v5/status | jq .
```

> The use of `jq` is optional, but makes the output easier to read.

The output looks like:

```json
{
  "users": {
    "finalUsers": [
      {
        "id": 2,
        "email": "ci@yontrack.com",
        "fullName": "Jenkins",
        "groups": []
      },
      {
        "id": 4,
        "email": "damien@yontrack.com",
        "fullName": "Yontrack service account",
        "groups": []
      }
    ],
    "conflicts": {
      "damien.coraboeuf@yontrack.com": [
        {
          "id": 3,
          "email": "damien@yontrack.com",
          "fullName": "Damien",
          "groups": [
            "Administrators"
          ]
        },
        {
          "id": 4,
          "email": "damien@yontrack.com",
          "fullName": "Yontrack service account",
          "groups": []
        }
      ]
    }
  }
}
```

The `finalUsers` section contains the users that will be kept in V5, together with their groups.

The `conflicts` section contains the list of emails, and their associated users, which are duplicated among several users.

In the example above, we have an issue, because their is no administrator user left in V5.

Which action should be taken?

* either you perform some cleanup _before_ the migration, and remove the duplicated users
* or you perform the migration, and the administrator user will be created automatically using the values listed in the previous section.

### Migration of group mappings

If your configuration as code looks like:

```yaml
ontrack:
  admin:
    group-mappings:
    - provider: "oidc"
      providerKey: "okta"
      providerGroup: "ontrack-admin"
      group: "Administrators"
```

you can now use:

```yaml
ontrack:
  admin:
    group-mappings:
      - idp: "ontrack-admin"
        group: "Administrators"
```

In short, since only one source of authentication is supported, it's now not needed
any longer to specify the authentication provider.

## Migration of data

> Any file on the Yontrack & Elasticsearch volumes can be discarded: they can be recreated.

### Migration of Postgres data

> If your database is not managed by the chart, which is recommended,
> you may keep your current version of Postgres or upgrade to at least 17.

If you are using the Postgres database in a container managed by the chart,
the version of Postgres has changed from 15 to 17 and the database data storage
must be migrated.

Follow these steps _before the migration to Yontrack 5.

#### Backup

Make absolutely sure to take a backup of your database before starting the migration.

You can use the `pg_dump` command to do that.

> You'll need a PG dump as a SQL file.

#### Scrap everything

Undeploy Yontrack completely, including the PVC used by the database.

#### Deploy Yontrack 5

Deploy Yontrack 5. It'll create a new database (empty).

#### Restore the backup

> If using ArgoCD for your deployments, create a "deny" sync window on your application to prevent any sync during the migration.

* Scale down the Yontrack instance:

```bash
kubectl scale sts/$INSTANCE-yontrack-chart --replicas 0
```

* Scale down the Postgres instance of Yontrack:

```bash
kubectl scale sts/$INSTANCE-postgresql --replicas 0
```

* Delete the Postgres PVC:

```bash
kubectl delete pvc/data-$INSTANCE-postgresql-0
```

* Scale up the Postgres instance to force the recreation of the PVC:

```bash
kubectl scale sts/$INSTANCE-postgresql --replicas 1
```

* Restore the Postgres database:

```bash
cat dump.sql | kubectl exec -i pod/$INSTANCE-postgresql-0 \
  -c postgresql -- \
  env PGPASSWORD=ontrack \
  psql \
  --username ontrack \
  --no-password \
  --dbname ontrack
```

```bash
kubectl exec -it pod/$INSTANCE-postgresql-0 -c postgresql -- \
  env PGPASSWORD=ontrack \
  psql \
  --username ontrack \
  --no-password \
  --dbname ontrack
```

and to check the number of tables (for example):

```sql
SELECT table_name
FROM information_schema.tables
WHERE table_schema = 'public'
AND table_type = 'BASE TABLE';
```

* Restore the Yontrack service:

```bash
kubectl scale sts/$INSTANCE-yontrack-chart --replicas 1
```

#### Post migration

> If using ArgoCD for your deployments, remove the "deny" sync window 
> that you had created before the migration.

## Migration of Elasticsearch

Elasticsearch has been upgraded from 7.17.3 to 9.2.0.

If you're using an external Elasticsearch cluster, you'll need to upgrade it to at least version 9.

If you're using the Yontrack Helm chart and deploy Elasticsearch as a service, no action is required. The following things will be done automatically:

1. the old Elasticsearch PVC will be unbound (we may need to delete it manually, depending on your setup)
2. a new Elasticsearch PVC will be created for the updated Elasticsearch version
3. the Yontrack `Pod` has now an init container that will wait for Elasticsearch to be ready before starting the application
4. the Elasticsearch new indices will be created and populated on startup (only once)
