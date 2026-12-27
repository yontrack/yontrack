import com.avast.gradle.dockercompose.ComposeExtension
import net.nemerosa.ontrack.build.Coverage
import net.nemerosa.ontrack.build.DependencyLocking
import net.nemerosa.ontrack.build.ItStack
import net.nemerosa.ontrack.build.ItStackInstance
import org.springframework.boot.gradle.plugin.SpringBootPlugin

// Locks the plugin classpath of the root project into buildscript-gradle.lockfile (#1752). It has
// to be done here, before the plugins below are resolved; the subprojects' plugin classpaths are
// locked by DependencyLocking.
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
    dependencyLocking {
        lockMode.set(LockMode.STRICT)
    }
    // Guava of the plugin classpath (32.1.2-jre via Jib) pinned past CVE-2026-102554 (fixed in
    // 33.7.2). Never shipped, but in the dependency graph. Remove once the Jib plugin brings
    // >= 33.7.2.
    dependencies {
        constraints {
            classpath("com.google.guava:guava:33.7.2-jre")
        }
    }
}

plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    id("org.springframework.boot") version "4.2.1" apply false
    id("com.avast.gradle.docker-compose") version "0.17.12"
    id("com.google.cloud.tools.jib") version "3.5.1" apply false
    id("com.github.node-gradle.node") version "7.1.0" apply false
    // The SBOM of the application (#2179), applied by ontrack-ui only
    id("org.cyclonedx.bom") version "3.6.1" apply false
    // Versioning logic moved into buildSrc plugin
    id("net.nemerosa.ontrack.versioning")
}

/**
 * Meta information
 */

group = "net.nemerosa.ontrack"

/**
 * Versioning is provided by the net.nemerosa.ontrack.versioning plugin in buildSrc
 */

/**
 * Sharing all Spring Boot dependencies: see the platforms declared on every Java project below.
 */

allprojects {
    repositories {
        mavenCentral {
            // Node.js is not on Maven Central: the node plugin downloads it from nodejs.org through
            // a repository of its own (#2201). Unfiltered, Central is asked first for `org.nodejs`
            // on every resolution, and a 429 on that request fails the build.
            content { excludeGroup("org.nodejs") }
        }
    }

    // STRICT dependency locking of every configuration, and the resolveAndLockAll task (#1752).
    // Lockfiles are written with `./gradlew resolveAndLockAll --write-locks`, see DEVELOPMENT.md.
    DependencyLocking.configure(this)
}

subprojects {

    version = rootProject.version

}

// ===================================================================================================================
// Docker compose
// ===================================================================================================================

// The integration test stack is an *instance* of this checkout, the way the
// development stack is: its Compose project and every port it publishes are
// derived from a slot, so that several worktrees can run `integrationTest` at
// the same time. The main working copy takes slot 0 and keeps the historical
// ports -- which is what every CI runner, a fresh clone, also gets.
// See docs/adr/0012-parallel-integration-test-stacks.md.
//
// As in ontrack-kdsl-acceptance, claiming the slot probes ports and fails when
// none is free, so it happens at *execution* time rather than here: this is the
// root build file, configured by every Gradle invocation, and no invocation
// should pay for -- or die on -- a probe for a stack it is not going to start.
// Naming the Compose project costs nothing and stays eager.
val itNames = ItStack.names(rootDir)
val itStack: ItStackInstance by lazy { ItStack.resolve(rootDir) }
val itComposeEnvironment: Provider<Map<String, String>> = provider { itStack.composeEnvironment }

configure<ComposeExtension> {
    createNested("integrationTest").apply {
        useComposeFiles.addAll(listOf("compose/docker-compose-it.yml"))
        setProjectName(itNames.projectName)
        environment.putAll(itComposeEnvironment)
    }
    createNested("local").apply {
        useComposeFiles.addAll(listOf("compose/docker-compose-local.yml"))
        setProjectName("local")
    }
}

// The one place the slot is claimed on purpose, rather than as a side effect of
// a Compose task reading its ports. The Compose tasks run it first, so a
// checkout with no free slot fails here, with the message as it is written --
// rather than inside Gradle's provider machinery, which buries it under three
// layers of "Failed to query the value of property 'environment'".
val itStackSlot = tasks.register("itStackSlot") {
    group = "verification"
    description = "Claims this checkout's integration test slot and records it in ${ItStack.INSTANCE_ENV_PATH}"
    doFirst {
        // Recorded before the stack comes up rather than after, so that the
        // ports are discoverable even when it fails to start.
        itStack.writeInstanceEnv(rootProject.file(ItStack.INSTANCE_ENV_PATH))
        logger.lifecycle("[it-stack] ${itStack.describe()}")
    }
}

// Compose builds before it starts, and both phases read the ports, so the claim
// has to come before the earliest of them.
listOf("integrationTestComposeBuild", "integrationTestComposeUp").forEach { name ->
    tasks.named(name) {
        dependsOn(itStackSlot)
    }
}

// The development stack is driven by scripts/dev-stack.sh rather than by the
// compose plugin: it supervises the backend and the frontend as well as the
// middleware, and it has to keep working when the build itself does not.
// These tasks are thin delegations so that there is a single implementation
// of the slot and port arithmetic.

val devStackScript = "$rootDir/scripts/dev-stack.sh"

tasks.register<Exec>("devStackUp") {
    group = "development"
    description = "Starts the local development stack (middleware, backend, frontend)"
    commandLine(devStackScript, "up")
}

tasks.register<Exec>("devStackDown") {
    group = "development"
    description = "Stops the local development stack"
    commandLine(devStackScript, "down")
}

tasks.named("localComposeUp") {
    dependsOn(":ontrack-ui:jibDockerBuild")
    dependsOn(":ontrack-web-core:dockerBuild")
}

// ===================================================================================================================
// Java projects
// ===================================================================================================================

val javaProjects = subprojects.filter {
    it.path != ":ontrack-web-core"
}

configure(javaProjects) {

    apply(plugin = "java")
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jetbrains.kotlin.plugin.spring")

    // ===============================================================================================================
    // Test coverage collection (#1818)
    //
    // The plugin is applied *unconditionally* and only the agent is gated on `-Pcoverage`. That
    // split is not the obvious reading of "behind a property", and it is deliberate: under the
    // STRICT dependency locking of #1752 a configuration with no lock state fails the build, and
    // `resolveAndLockAll --write-locks` records whatever configurations exist when it runs.
    // Applying the plugin conditionally would make `jacocoAgent` and `jacocoAnt` appear and
    // disappear with the property, so the lockfiles could only ever be right for one of the two
    // invocations. Applied always, gated on the agent, there is one lock state for every build.
    //
    // No report task is wired here and nothing hangs off `check`: the reports, their exclusions
    // and the COVERAGE.* stamps belong to #1821 and #1822.
    // ===============================================================================================================

    apply(plugin = "jacoco")

    configure<JacocoPluginExtension> {
        toolVersion = Coverage.JACOCO_VERSION
    }

    java {
        toolchain {
            languageVersion = JavaLanguageVersion.of(25)
        }
    }

    tasks.withType<JavaCompile> {
        options.compilerArgs.add("-parameters")
    }

    kotlin {
        jvmToolchain(25)
        compilerOptions {
            freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
            languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_3)
        }
    }

    tasks.named<Test>("test") {
        useJUnitPlatform()
        exclude("**/*IT.class")
        // A module whose tests are all *IT classes still has test classes left after the
        // exclusion -- fixtures, support code -- and Gradle 9 fails a test task which has
        // sources but discovers no test in them. The exclusion is what empties it, on purpose.
        failOnNoDiscoveredTests = false
    }

    val integrationTest = tasks.register<Test>("integrationTest") {
        group = "verification"
        description = "Integration tests"
        useJUnitPlatform()

        // Only include classes whose names end with 'IT'
        include("**/*IT.class")
        // Set the test classes directory to be the same as the unit tests
        testClassesDirs = sourceSets["test"].output.classesDirs
        classpath = sourceSets["test"].runtimeClasspath

        shouldRunAfter("test")
        minHeapSize = "128m"
        maxHeapSize = "3072m"
        // Never restored from the build cache (#1870). What these tests check lives outside
        // their declared inputs -- the database, Elasticsearch, the real GitHub, GitLab and
        // Bitbucket APIs -- and some of what they produce is not a declared output: the
        // ontrack-docs ITs write the generated documentation `buildDocs` renders.
        outputs.cacheIf("integration tests run against live services") { false }
        dependsOn(":integrationTestComposeUp")
        finalizedBy(":integrationTestComposeDown")

        // Point the tests at this checkout's instance of the stack. Without
        // these the defaults baked into the code -- localhost:5432 and
        // friends -- would send every worktree to the same containers.
        // Contributed as an argument provider rather than as plain system
        // properties so that the slot is claimed when the task runs rather
        // than when the root build file is configured.
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            itStack.systemProperties.map { (key, value) -> "-D$key=$value" }
        })

        // One Quartz scheduler per Spring context (#2077): the job scheduler is clustered through
        // the database, and the integration tests of several modules - and the several contexts of
        // one module - share it. With one name each, none runs, nor removes, the jobs of another.
        // Resolved by Spring, once per context.
        systemProperty("spring.quartz.scheduler-name", "it-\${random.uuid}")
    }

    // Synchronization with shutting down the database
    rootProject.tasks.named("integrationTestComposeDown") {
        mustRunAfter(integrationTest)
    }

    // The agent, on the test tasks whose Gradle JVM is measured -- `test` and `integrationTest`,
    // per Coverage.SESSION_TYPES. Off unless `-Pcoverage` is set: instrumentation costs run time on
    // every build, and the design accepts that cost on coverage runs only.
    //
    // Each task writes its own `build/jacoco/<task>.exec`, tagged with a session ID naming its
    // origin (`unit`, `integration`, or `integration-<shard>` when COVERAGE_SESSION_SUFFIX is set
    // by the CI workflow). The merged report's Sessions page reads those back (#1821).
    val coverageEnabled = providers.gradleProperty(Coverage.GRADLE_PROPERTY).isPresent
    val coverageSessionSuffix = providers.environmentVariable(Coverage.SESSION_SUFFIX_ENV).orNull

    tasks.withType<Test>().configureEach {
        val coverageSessionId = Coverage.sessionId(name, coverageSessionSuffix)
        extensions.configure<JacocoTaskExtension> {
            isEnabled = coverageEnabled && coverageSessionId != null
            if (coverageSessionId != null) {
                setDestinationFile(
                    layout.buildDirectory.file(Coverage.execFilePath(name)).get().asFile
                )
                sessionId = coverageSessionId
            }
        }
    }

    // Inclusion in lifecycle
    tasks.check {
        dependsOn(integrationTest)
    }

    // `org.hamcrest:hamcrest-core:3.0` is an empty deprecation stub -- a single class named
    // HamcrestCoreIsDeprecated -- standing in for `org.hamcrest:hamcrest`, which carries the real
    // org.hamcrest.core classes and is on the test classpaths anyway. It used to arrive through junit:junit 4,
    // and the build excluded it only on the junit-vintage-engine edge while junit:junit also came in
    // through ontrack-test-utils. With the BOM as a platform it landed on the runtime test classpaths
    // but not on the compile ones, and that is not a state dependency locking can hold:
    // `resolveAndLockAll` resolves with the lock constraints off and records no hamcrest-core on
    // testCompileClasspath, while the compile tasks resolve with them on and find one -- "Resolved
    // 'org.hamcrest:hamcrest-core:3.0' which is not part of the dependency lock state". #1753
    // junit:junit and the vintage engine are gone since #1844; the exclusion stays so that no other path
    // can bring the stub back into that state.
    configurations.configureEach {
        exclude(group = "org.hamcrest", module = "hamcrest-core")
    }

    // ===============================================================================================================
    // Dependency management (#1753)
    //
    // The Spring Boot BOM used to be imported by io.spring.dependency-management, applied to every
    // subproject; it is now a Gradle platform. The two are not the same mechanism: the plugin
    // *overrode* the version of every module it managed, wherever it appeared in the graph, while a
    // platform only takes part in conflict resolution. Every difference that makes shows up in the
    // lockfiles introduced by #1752, which is why the switch was done after locking rather than with
    // it.
    //
    // `platform`, not `enforcedPlatform`: an enforced platform would force org.jetbrains.kotlin:*
    // to the Kotlin the BOM pins with nothing able to lift it again, and this build has compiled
    // with a newer Kotlin than the BOM's before (Boot 3.5 pinned 1.9.25). Boot 4.2.1 pins 2.4.21,
    // the version below, so for now the two agree.
    //
    // The BOM property overrides that went with the plugin -- `extra["kotlin.version"]` and
    // `extra["kotlin-coroutines.version"]`, which io.spring.dependency-management resolved against
    // the project's extra properties -- have no equivalent for a Gradle platform: the properties of
    // a published BOM are already substituted in its POM. They are replaced by declaring, at the
    // versions this build wants, the two BOMs that the Spring Boot BOM imports itself; conflict
    // resolution then keeps the higher of the two.
    //
    // The `dependencyManagement { dependencies { ... } }` entries become plain constraints. None of
    // those modules is managed by the Spring Boot BOM, so they only ever supplied a version to a
    // module declared without one.
    // ===============================================================================================================

    val kotlinVersion = "2.4.21"
    val kotlinCoroutinesVersion = "1.11.0"
    val jjwtVersion = "0.12.6"
    val greenMailVersion = "1.6.15"
    val mockkVersion = "1.14.11"
    val jgitVersion = "6.10.1.202505221210-r"
    val msgpackCoreVersion = "0.9.12"
    val commonsBeanutilsVersion = "1.11.0"
    val fabric8Version = "7.9.0"
    // Spring AI, for the AI assistant (#2245, ADR 0025). Each line is built on one Boot minor: 2.1.x
    // on Boot 4.2 / Framework 7.1 (#2262). A Spring AI minor ahead of the Boot BOM lifts the Framework
    // past it, so move the two together (doc/dev-guide/backend/ai-spring-ai.md).
    val springAiVersion = "2.1.1"
    // Anthropic SDK backend for Claude on Microsoft Foundry: the version of anthropic-java-core
    // that spring-ai-anthropic brings (3.18.0 for Spring AI 2.1.1). Move them together.
    val anthropicSdkVersion = "3.18.0"
    // MCP Java SDK, for the MCP server (#2303): the version of mcp-core that mcp-spring-webmvc of
    // Spring AI brings (2.2.1 for Spring AI 2.1.1). Move them together.
    val mcpSdkVersion = "2.2.1"

    // The BOMs. The Spring Boot one is what io.spring.dependency-management imported; the other two
    // are the BOMs it imports itself, restated at the versions this build wants, in place of the
    // `extra["kotlin.version"]` / `extra["kotlin-coroutines.version"]` property overrides.
    val platforms = listOf(
        SpringBootPlugin.BOM_COORDINATES,
        "org.jetbrains.kotlin:kotlin-bom:$kotlinVersion",
        "org.jetbrains.kotlinx:kotlinx-coroutines-bom:$kotlinCoroutinesVersion",
        // Spring AI (#2245, ADR 0025): the model modules of ontrack-extension-ai, never a starter
        "org.springframework.ai:spring-ai-bom:$springAiVersion",
    )

    // The former `dependencyManagement { dependencies { ... } }` entries, one constraint each.
    val versionConstraints = listOf(
        "commons-io:commons-io:2.18.0",
        "org.jsoup:jsoup:1.23.2",
        "org.apache.commons:commons-math3:3.6.1",
        "org.apache.commons:commons-text:1.13.0",
        "org.jgrapht:jgrapht-core:1.5.2",
        "com.opencsv:opencsv:5.10",
        // HTML report of the findings (#2300): a typed DSL escaping every text and attribute
        "org.jetbrains.kotlinx:kotlinx-html-jvm:0.12.0",
        // Jackson 3 from 3.0 on (#1843); 3.0.6 is the last one on Jackson 3.1, as the Spring Boot BOM
        "com.networknt:json-schema-validator:3.0.6",
        // Jackson 3 providers from 3.0 on; the Spring Boot BOM manages 2.10 (#1843)
        "com.jayway.jsonpath:json-path:3.0.0",
        "com.slack.api:slack-api-client:1.38.0",
        "org.springframework.vault:spring-vault-core:4.1.0",
        // CEL, for the success and failure conditions of the `http` notification channel (#2154). It
        // brings protobuf-java and Guava, which nothing else of the build uses; its Guava is the one
        // pinned for the plugin classpath above.
        "dev.cel:cel:0.15.0",
        // Kubernetes client, for the Jobs of the Kubernetes extension (#2171). Not managed by the
        // Spring Boot BOM. The mock server is for its tests only.
        "io.fabric8:kubernetes-client:$fabric8Version",
        "io.fabric8:kubernetes-httpclient-jdk:$fabric8Version",
        "io.fabric8:kubernetes-server-mock:$fabric8Version",
        // Claude on Microsoft Foundry, for the AI assistant (#2245). Not in the Spring AI BOM.
        "com.anthropic:anthropic-java-foundry:$anthropicSdkVersion",
        // The MCP Java SDK, for the MCP server (#2303, ADR 0026). Not in the Spring AI BOM: the
        // version its `mcp-spring-webmvc` is built on (2.2.1 for Spring AI 2.1.1). Move them together.
        "io.modelcontextprotocol.sdk:mcp-core:$mcpSdkVersion",
        "io.modelcontextprotocol.sdk:mcp-json-jackson3:$mcpSdkVersion",

        "io.jsonwebtoken:jjwt-api:$jjwtVersion",
        "io.jsonwebtoken:jjwt-impl:$jjwtVersion",

        "com.icegreen:greenmail:$greenMailVersion",
        "com.icegreen:greenmail-spring:$greenMailVersion",

        "io.mockk:mockk:$mockkVersion",
        "io.mockk:mockk-jvm:$mockkVersion",
        "io.mockk:mockk-dsl:$mockkVersion",
        "io.mockk:mockk-dsl-jvm:$mockkVersion",

        // Counting the SQL queries of the integration tests (QueryCounter in ontrack-it-utils, #2080)
        "net.ttddyy:datasource-proxy:1.11.0",

        // Local clones of the Git repositories (ontrack-git). The pure-Git support is gone (#1924), but
        // GitHub, GitLab and Bitbucket still walk their commits and merge their branches on a clone.
        "org.eclipse.jgit:org.eclipse.jgit:$jgitVersion",

        // Transitive libraries pinned past their managed versions to clear the HIGHs of the backend
        // image scan. Each pin goes once its source brings a fixed version by itself.
        // - msgpack-core (0.9.8 via influxdb-java 2.25): CVE-2026-21452 (fixed in 0.9.11).
        //   Remove once influxdb-java brings msgpack-core >= 0.9.11.
        "org.msgpack:msgpack-core:$msgpackCoreVersion",
        // - commons-beanutils (1.10.0 via opencsv 5.10): CVE-2025-48734 (fixed in 1.11.0).
        //   Remove once opencsv brings commons-beanutils >= 1.11.0.
        "commons-beanutils:commons-beanutils:$commonsBeanutilsVersion",
    )

    // Declared on every dependency bucket of every source set -- main, test, and the testFixtures
    // one that java-test-fixtures adds in a dozen projects -- because a resolvable classpath only
    // ever extends the buckets of its own source set, and the Kotlin plugin's `*DependenciesMetadata`
    // configurations extend `api` and `compileOnly` rather than `implementation`. The plugin this
    // replaces covered every configuration of the project, so this is the closest equivalent.
    //
    // `configurations.matching` rather than a direct lookup: `api` and `compileOnlyApi` only exist
    // once java-library is applied, which happens when the subproject's own build script is
    // evaluated -- after this one.
    //
    // Not on `testApi` / `testCompileOnlyApi`, though: nothing declares a dependency there, and
    // Kotlin 2.3 warns about any dependency in the API buckets of the test source set.
    sourceSets.configureEach {
        val apiBuckets = if (name == SourceSet.TEST_SOURCE_SET_NAME) {
            emptySet()
        } else {
            setOf(apiConfigurationName, compileOnlyApiConfigurationName)
        }
        val buckets = apiBuckets + setOf(
            implementationConfigurationName,
            compileOnlyConfigurationName,
            runtimeOnlyConfigurationName,
            annotationProcessorConfigurationName,
        )
        configurations.matching { it.name in buckets }.configureEach {
            platforms.forEach { dependencies.add(project.dependencies.platform(it)) }
            versionConstraints.forEach {
                dependencyConstraints.add(project.dependencies.constraints.create(it))
            }
        }
    }

    // No Jackson 2 (#1843, ADR 0016). The Elasticsearch client, used by the metrics export of
    // ontrack-extension-elastic only (#1882), brings it for its `JacksonJsonpMapper` only:
    // Yontrack gives the client the `Jackson3JsonpMapper`. The rule removes it wherever the client
    // comes from. The fabric8 Kubernetes client 7.x needs it for real and keeps it, at the version
    // the Spring Boot BOM manages (ADR 0016, amendment of #2174).
    dependencies.components.withModule("co.elastic.clients:elasticsearch-java") {
        allVariants {
            withDependencies {
                removeAll {
                    it.group == "com.fasterxml.jackson.core" && it.name in setOf("jackson-core", "jackson-databind")
                }
            }
        }
    }

    dependencies {
        implementation(kotlin("stdlib"))
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core")
        implementation("jakarta.validation:jakarta.validation-api")

        runtimeOnly("org.hibernate.validator:hibernate-validator")
        // The Validator bean, auto-configured by spring-boot-autoconfigure before Spring Boot 4
        runtimeOnly("org.springframework.boot:spring-boot-validation")

        testImplementation("org.springframework.boot:spring-boot-starter-test")
        testImplementation("org.jetbrains.kotlin:kotlin-test")
        testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
        testImplementation("io.mockk:mockk")
        testImplementation("io.mockk:mockk-jvm")
        testImplementation("io.mockk:mockk-dsl")
        testImplementation("io.mockk:mockk-dsl-jvm")

        // See https://github.com/junit-team/junit5/issues/4374
        testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    }

}

// ===================================================================================================================
// searchPerfTest (#1886)
//
// Search on a large dataset -- 100k builds, 1M commits -- on the Postgres of the integration test
// stack, in a database of its own: EXPLAIN assertions on each query shape, p95 latencies and the
// time of a full rebuild, written to a JSON report. Separate from `integrationTest` and hanging off
// nothing: it takes minutes, and it is run on its own, nightly (#1887) or by hand.
//
// A JavaExec rather than a Test task: it is one measured sequence -- load, EXPLAIN, measure,
// rebuild -- and not a set of independent tests. It reuses the integration test stack and its
// slot exactly as `integrationTest` does.
//
// `doc/dev-guide/search-perf-test.md` is the page.
// ===================================================================================================================

project(":ontrack-service") {
    val searchPerfReport = layout.buildDirectory.file("reports/search-perf/search-perf.json")
    val testSourceSet = the<SourceSetContainer>()["test"]
    val searchPerfTest = tasks.register<JavaExec>("searchPerfTest") {
        group = "verification"
        description = "Search performance test: EXPLAIN assertions, p95 latencies and rebuild time on a large dataset"
        classpath = testSourceSet.runtimeClasspath
        mainClass.set("net.nemerosa.ontrack.service.search.perf.SearchPerf")
        maxHeapSize = "1g"
        outputs.upToDateWhen { false }
        outputs.cacheIf("measures a live database") { false }
        dependsOn(":integrationTestComposeUp")
        finalizedBy(":integrationTestComposeDown")
        // Not measured while the integration tests load the same database server
        mustRunAfter(javaProjects.map { "${it.path}:integrationTest" })
        // Same instance of the stack as `integrationTest`
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            itStack.systemProperties.map { (key, value) -> "-D$key=$value" }
        })
        // -PsearchPerf.scale=0.1 for a smaller dataset, -PsearchPerf.rounds=N for more samples,
        // -PsearchPerf.reuse=true to keep the dataset of the previous run, -PsearchPerf.rebuild=false
        // to skip the rebuild, -PsearchPerf.analyze=q1,q2 for the plans of some queries only,
        // -PsearchPerf.names=false without the lookup of the names (see the page)
        listOf("searchPerf.scale", "searchPerf.rounds", "searchPerf.reuse", "searchPerf.rebuild", "searchPerf.analyze", "searchPerf.names").forEach { name ->
            providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
        }
        systemProperty("searchPerf.report", searchPerfReport.get().asFile.absolutePath)
    }
    rootProject.tasks.named("integrationTestComposeDown") {
        mustRunAfter(searchPerfTest)
    }
}

// ===================================================================================================================
// The local merge-and-report path (#1823)
//
// `./gradlew coverageReport` gives a contributor the reports and the figures the `coverage` job of
// .github/workflows/ci.yml produces, from the execution data this checkout already holds:
//
//     ./gradlew test integrationTest -Pcoverage      # and kdslAcceptanceTest / uiTest, if you have the time
//     ./gradlew coverageReport
//
// It reimplements nothing. The exclusion list, the `jacococli report` invocations and the six sets
// of figures are `scripts/coverage-report.sh` and `scripts/coverage-metrics.sh`, which the
// workflow calls too -- the whole point being that CI and a local run cannot disagree about what
// "72.4" means. What this adds is the entry point and the two things Gradle knows and a shell
// script does not: where the execution data is, and where the JaCoCo command line tool is.
//
// `doc/dev-guide/coverage.md` is the page; it also says what a local run cannot reproduce.
// ===================================================================================================================

val coverageExecDir: Directory = layout.buildDirectory.dir("coverage/exec").get()
val coverageReportDir: Directory = layout.buildDirectory.dir("coverage/reports").get()

// The command line tool, resolved by Gradle rather than downloaded by the script: it is then the
// exact artefact this build is locked to, and a local run needs no network. It is the `jacocoCli`
// configuration `ontrack-kdsl-acceptance` already declares for its container dumps (#1819) --
// a second one here would need its own lock state for no gain. Read through a provider because
// that project is evaluated after this script; by the time a task runs, it is there.
//
// `org.jacoco.cli` pulls `org.jacoco.core` and `org.jacoco.report` with it, and the dump task uses
// all three as a classpath. The script wants one `java -jar`, so it gets the `nodeps` artefact,
// which is the shaded one and needs nothing else.
val jacocoCliJar: Provider<String> = provider {
    project(":ontrack-kdsl-acceptance").configurations.getByName("jacocoCli")
        .single { it.name.startsWith("org.jacoco.cli") }
        .absolutePath
}

val coverageStage = tasks.register<Exec>("coverageStage") {
    group = "verification"
    description = "Lays this checkout's JaCoCo execution data out the way the CI artefacts are laid out"
    workingDir = rootDir
    commandLine(
        "$rootDir/scripts/coverage-report.sh", "stage",
        rootDir.absolutePath, coverageExecDir.asFile.absolutePath,
    )
    // Never up to date: the whole question is what the last test run left behind.
    outputs.upToDateWhen { false }
}

val coverageJacocoReport = tasks.register<Exec>("coverageJacocoReport") {
    group = "verification"
    description = "Builds the per-type and merged JaCoCo reports from the staged execution data"
    dependsOn(coverageStage)
    workingDir = rootDir
    commandLine(
        "$rootDir/scripts/coverage-report.sh", "report",
        coverageExecDir.asFile.absolutePath, coverageReportDir.asFile.absolutePath,
    )
    // The checkout itself, where CI passes the `coverage-classes` artefact: the classes that ran
    // locally are the ones in this build directory.
    environment("COVERAGE_TREE", rootDir.absolutePath)
    outputs.upToDateWhen { false }
    doFirst {
        environment("COVERAGE_JACOCO_CLI", jacocoCliJar.get())
    }
}

val coverageFigures = tasks.register<Exec>("coverageFigures") {
    group = "verification"
    description = "Prints the six sets of coverage figures from the reports"
    dependsOn(coverageJacocoReport)
    workingDir = rootDir
    commandLine("$rootDir/scripts/coverage-metrics.sh", coverageReportDir.asFile.absolutePath)
    outputs.upToDateWhen { false }
    // The figures are all-or-nothing by design -- coverage-metrics.sh emits no partial document --
    // and the commonest local reason to have none is a frontend suite that was never run. That is
    // not a reason to throw away the HTML reports that were just built, so it warns.
    isIgnoreExitValue = true
    doLast {
        if (executionResult.get().exitValue != 0) {
            logger.warn(
                "[coverage] no figures: scripts/coverage-metrics.sh failed. The commonest cause is a " +
                        "missing Jest summary -- run `./gradlew :ontrack-web-core:testCoverage -Pcoverage` " +
                        "for COVERAGE.UI_UNIT. The JaCoCo reports below are unaffected."
            )
        }
    }
}

tasks.register("coverageReport") {
    group = "verification"
    description = "Merges this checkout's coverage execution data into the same reports and figures as CI"
    dependsOn(coverageFigures)
    doLast {
        logger.lifecycle("[coverage] reports: ${coverageReportDir.asFile}")
        logger.lifecycle("[coverage]   merged, with its Sessions page: ${coverageReportDir.asFile}/merged/html/index.html")
        logger.lifecycle("[coverage] see doc/dev-guide/coverage.md for what these figures mean")
    }
}
