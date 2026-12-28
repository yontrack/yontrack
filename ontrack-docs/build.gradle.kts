plugins {
    `java-library`
}

description = "Generation of the Yontrack documentation."

dependencies {
    testImplementation("org.jetbrains.kotlin:kotlin-reflect")
    testImplementation(testFixtures(project(":ontrack-it-utils")))
    testImplementation(project(":ontrack-ui"))

    // Extensions needed for the docs
    testImplementation(project(":ontrack-extension-auto-versioning"))
    testImplementation(project(":ontrack-extension-config"))
    testImplementation(project(":ontrack-extension-notifications"))
    testImplementation(project(":ontrack-extension-workflows"))

    testRuntimeOnly(project(":ontrack-extension-support"))
}

// ===== Mkdocs

// The audit-trail test vectors are published with the docs, as a ZIP linked from the audit trail page.
// The ZIP is generated next to that page, and git-ignored.
val auditTrailTestVectors = tasks.register<Zip>("auditTrailTestVectors") {
    group = "documentation"
    description = "Package the audit-trail test vectors for the documentation"

    from(rootProject.file("ontrack-extension-audit-trail/src/test/resources/audit-trail/test-vectors"))
    into("test-vectors")
    archiveFileName.set("audit-trail-test-vectors.zip")
    destinationDirectory.set(file("docs/content/audit-trail"))
}

val venvDir = file(".venv")

/**
 * Where hooks/corpus.py writes the corpus of the documentation
 */
val docsCorpusDir: File = layout.buildDirectory.dir("corpus").get().asFile

/**
 * Pages the corpus must hold for its generated reference to be there
 */
val REQUIRED_CORPUS_PAGES = listOf(
    "content/generated/events/index.md",
    "content/generated/templating/functions/index.md",
)
val venvPython = file("$venvDir/bin/python")
val venvMkdocs = file("$venvDir/bin/mkdocs")

// Task 1: Create virtual environment
tasks.register<Exec>("createVenv") {
    group = "documentation"
    description = "Create Python virtual environment"

    inputs.file("pyproject.toml")
    outputs.dir(venvDir)

    commandLine("python3", "-m", "venv", ".venv")

    doFirst {
        println("Creating Python virtual environment...")
    }
}

// Task 2: Install dependencies (including mkdocs)
tasks.register<Exec>("installDeps") {
    group = "documentation"
    description = "Install Python dependencies from local setup"

    dependsOn("createVenv")

    // Run only if venv exists and dependencies might be stale
    onlyIf { venvDir.exists() }

    commandLine(venvPython.absolutePath, "-m", "pip", "install", ".")

    // Track input files to detect when reinstall is needed
    inputs.files("pyproject.toml")
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional()
    outputs.file("$venvDir/.deps-installed")

    doFirst {
        println("Installing Python dependencies...")
    }

    doLast {
        // Touch marker file to track installation
        file("$venvDir/.deps-installed").writeText(System.currentTimeMillis().toString())
    }
}

tasks.register<Exec>("buildDocs") {
    group = "documentation"
    description = "Build MkDocs documentation"

    mustRunAfter("integrationTest")

    dependsOn("installDeps")
    dependsOn(auditTrailTestVectors)

    workingDir = projectDir
    environment("YONTRACK_VERSION", project.version.toString())
    environment("YONTRACK_DOCS_TITLE", "Yontrack ${project.version} documentation")
    commandLine(
        venvMkdocs.absolutePath, "build",
    )

    // Define inputs and outputs for up-to-date checking
    inputs.dir("docs").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("hooks").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("mkdocs.yml")
    outputs.dir("$projectDir/site")
    // The corpus of the AI assistant and of the MCP server, written by hooks/corpus.py (#2313)
    outputs.dir(docsCorpusDir)

    doFirst {
        println("Building MkDocs documentation...")
    }
}

// ===== Corpus of the AI assistant and of the MCP server (#2313)

// The markdown of every page, as mkdocs renders it, with the generated reference: the backend image
// ships it in /app/docs (see `jib` in ontrack-ui/build.gradle.kts), where the `search_docs` and
// `read_doc` tools read it. The generated pages come from the integration tests, so the corpus needs
// them - and is checked for them: an image without the reference must not be built.
val docsCorpus = tasks.register("docsCorpus") {
    group = "documentation"
    description = "Corpus of the documentation for the AI assistant and the MCP server, with the generated reference"

    dependsOn("integrationTest", "buildDocs")

    val corpus = docsCorpusDir
    val required = REQUIRED_CORPUS_PAGES
    outputs.dir(corpus)

    doLast {
        val index = corpus.resolve("index.json")
        check(index.isFile) { "No index of the documentation corpus in $corpus" }
        val text = index.readText()
        required.forEach { path ->
            check(text.contains("\"$path\"")) {
                "The documentation corpus has no $path: the generated reference is missing. " +
                        "Run :ontrack-docs:integrationTest before :ontrack-docs:buildDocs."
            }
        }
    }
}

// Task 4: Clean generated documentation
tasks.register<Delete>("cleanDocs") {
    group = "documentation"
    description = "Clean generated documentation and virtual environment"

    delete("$projectDir/site")
    delete(venvDir)
}

tasks.named("clean") {
    dependsOn("cleanDocs")
}

tasks.named("build") {
    dependsOn("buildDocs")
}
