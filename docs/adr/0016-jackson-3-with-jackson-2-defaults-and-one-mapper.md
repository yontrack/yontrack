# Jackson 3 with Jackson 2 defaults and one mapper

Yontrack 6.0 moves from Jackson 2 (`com.fasterxml.jackson`) to Jackson 3 (`tools.jackson`), the
follow-up that [ADR 0015](0015-boot-4-before-jackson-3.md) left for after Spring Boot 4 (#1843).
Three decisions shape it.

## The JSON does not change: Jackson 2 defaults, written out

Jackson 3 changes a dozen defaults: properties sorted alphabetically, dates written as ISO strings
rather than timestamps, a `null` refused for a primitive, trailing tokens refused, the
properties without a view left out of a view, and more. Yontrack stores JSON — entity properties,
notification records, audit entries, settings — and compares some of it as text in SQL: the
notification records and the ingestion payloads are ordered and filtered on `->>'timestamp'`. A
changed default is a changed storage format, or a changed API.

So `ObjectMapperFactory` builds from `JsonMapper.builderWithJackson2Defaults()` and then writes
every setting out anyway, including the ones which `builderWithJackson2Defaults` does not set
(`DEFAULT_VIEW_INCLUSION`, `COMBINE_UNICODE_SURROGATES_IN_UTF8`, `ESCAPE_FORWARD_SLASHES`). The custom `JDK*` date
serializers stay, although Jackson 3 handles `java.time` by itself: they write the format the
stored JSON already has. Characterization tests, written on Jackson 2 and passing unchanged on
Jackson 3, pin the result — `ObjectMapperFactoryCharacterizationTest`, a notification record and
structure types as 5.x stores them, the output of the GraphQL `JSON` scalar, and the JSON a client
reads over HTTP.

Adopting a Jackson 3 default is a decision of its own, and none is taken here. The ad-hoc mappers
— the YAML ones, the JSON file types of auto-versioning, the REST clients — follow the same rule
with `configureForJackson2()` or `builderWithJackson2Defaults()`.

## One mapper configuration

5.x had several: `ObjectMapperFactory` for storage and GraphQL, a default Jackson 2 mapper in the
MVC converters, and Spring Boot's auto-configured one in the Elasticsearch client. They wrote a
`LocalDateTime` three ways — `"2025-11-04T09:12:30.123400Z"`, `[2025,11,4,9,12,30,123400000]` and
`"2025-11-04T09:12:30.1234"`.

The `JsonMapper` bean is now `ObjectMapperFactory.create()` (`JsonMapperConfiguration`), which
Spring Boot's own then backs off from. The MVC converters (`WebConfig`) and the Elasticsearch
client (`ElasticSearchConfiguration` and the metrics export, through `Jackson3JsonpMapper`) use
it. The REST payloads
therefore change: a date in a REST answer is now the string the rest of Yontrack writes, and the
migration page says so. No search document holds a date, and the metrics documents are converted
by `ObjectMapperFactory` before they reach the client, so the index content does not change.

The REST *clients* are the exception. Third-party APIs grow fields, so `restTemplateBuilder()`
keeps the lenient mapper Spring Framework 6 gave them — unknown properties ignored — on the
Jackson 2 defaults, rather than the storage mapper which rejects unknown properties.

## No Jackson 2 left

There is no `com.fasterxml.jackson.core`, `databind`, `datatype`, `dataformat` or `module`
reference in any source, main or test: `NoJackson2GuardTest` fails on a new one.
`com.fasterxml.jackson.annotation` stays, since Jackson 3 keeps the annotations under their old
package.

`spring-boot-jackson2` is gone, and so is Jackson 2 from the runtime. The libraries were moved to
their Jackson 3 versions: json-path 3 (`Jackson3JsonProvider`), json-schema-validator 3 (tests
only), the KDSL along with the rest, since it inherits Jackson from `ontrack-json`. Two had no
Jackson 3 version:

* **jjwt** has no Jackson 3 module. The GitHub App JWT is written by `JwtJsonSerializer`, a small
  jjwt `Serializer` over Jackson 3, and `jjwt-jackson` is no longer a dependency.
* **The Elasticsearch client** still depends on Jackson 2, for its `JacksonJsonpMapper` only. A
  component metadata rule in the root build removes `jackson-core` and `jackson-databind` from
  its dependencies, wherever it comes from — Spring Data Elasticsearch brings it too.

## What the compiler does not catch

Most of the move is a rename the compiler checks. Two changes of meaning are not:

* Jackson 3's `JsonNode` has a member `map(Function)`, which maps the node itself. In Kotlin a
  member wins over an extension, so `node.map { ... }` — the `Iterable.map` of Jackson 2 — still
  compiles when the lambda fits, and silently stops iterating. Every such call became
  `node.values().map { ... }`; the migration found them by listing the calls to
  `JsonNode.map` in the bytecode.
* The node accessors are strict: `stringValue()` (the old `textValue()`) and `intValue()` throw on
  a node of another type, `asText()` throws on an object or an array where it returned `""`, and
  gives `""` for a JSON `null` where it gave `"null"`. Where the lenient result was relied upon,
  the call says so (`stringValueOpt().orElse(null)`, `isValueNode` checks).

## Amendment, 2026-11-23: the Kubernetes client brings Jackson 2 back (#2174)

*No Jackson 2 left* no longer holds for the runtime. The Kubernetes extension (#2171) uses the
fabric8 `kubernetes-client` 7.x, which is built on Jackson 2. It brings `jackson-core`,
`jackson-databind`, `jackson-dataformat-yaml` and `jackson-datatype-jsr310`. Unlike the
Elasticsearch client, it cannot have them removed: its model classes are serialized with Jackson 2.
Yontrack's own sources are still free of Jackson 2, and `NoJackson2GuardTest` still checks them.
That test does not look at the classpath.

The Jackson 2 that comes along is the version the Spring Boot BOM manages (`jackson-2-bom`). So
it follows Boot's patch releases, and its CVEs show up in the backend image scan like any other.
#2174 cleared five of them by moving to Boot 4.1.3, which manages 2.21.8.

fabric8 8.0 is on Jackson 3, but it is built against Jackson 3.2. Taking it would lift the whole of
Yontrack's Jackson 3 past the 3.1 line that the Spring Boot BOM manages. The move to fabric8 8,
which takes Jackson 2 out again, waits until the Boot BOM manages Jackson 3.2.

## Amendment, 2026-12-20: the AI provider SDKs bring more of Jackson 2 (#2245)

The AI assistant ([ADR 0025](0025-yontrack-calls-an-ai-model-itself.md)) calls its models through
Spring AI, whose own modules are on Jackson 3. The vendor SDKs underneath are not:
`anthropic-java-core` (through `spring-ai-anthropic`) and `openai-java-core` (through
`spring-ai-openai`) are built on Jackson 2. On top of what fabric8 already brings, they add
`jackson-datatype-jdk8` and `jackson-module-kotlin` to the runtime. The AWS SDK of
`spring-ai-bedrock-converse` brings none: it shades its own.

The SDKs build their own Jackson 2 mappers and keep them to themselves. Nothing registers a
Jackson 2 `ObjectMapper` bean or an MVC converter, so the single mapper configuration holds, and
Yontrack's own sources still need no Jackson 2 import. As for fabric8, the Jackson 2 version is the
one the Spring Boot BOM manages. It stays until those SDKs move to Jackson 3.

## Amendment, 2026-12-22: `restClientBuilder()` replaces `restTemplateBuilder()` (#2269)

`RestTemplate` and `RestTemplateBuilder` are deprecated by Spring Framework 7.1 and Spring Boot 4.2.
The REST clients now build on `RestClient`, from `restClientBuilder()` in `ontrack-extension-support`
(and its copy in `ontrack-kdsl`). It carries the same lenient converter on the Jackson 2 defaults,
so what the clients send and accept does not change; the decision above holds as it stands.
