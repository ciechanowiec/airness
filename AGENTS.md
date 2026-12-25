<!-- BEGIN AIRNESS MANAGED: generic -->
## Airness harness

Follow the repository contract from general to specific:

1. Follow `README-guideline-software-project.adoc`.
2. Follow the complete Airness contract in `.airness/agent-guide.md`.
3. Follow each Airness stack layer below, where it applies.
4. Follow the project-owned instructions below the managed blocks.

Each step is binding, and a later step may strengthen but never weaken an earlier one. The inherited harness is the executable enforcement of this contract. Do not weaken, replace, duplicate, or version what Airness owns.

Before you report an assignment as complete, run the scouts that the section Scout Scopes of the guideline requires, as `.agents/skills/scout/SKILL.md` describes.
<!-- END AIRNESS MANAGED: generic -->

<!-- BEGIN AIRNESS MANAGED: java -->
## Airness Java layer

In every module that inherits `airness-parent-java`, also follow `.airness/agent-guide-java.md`.
<!-- END AIRNESS MANAGED: java -->

<!-- BEGIN AIRNESS MANAGED: node -->
## Airness node layer

Each directory a module lists in `airness.node.projects` is a node project. In it, also follow the Node projects domain of `.airness/agent-guide.md` and the sections that domain names.
<!-- END AIRNESS MANAGED: node -->

# Repository Guidelines

## Project Goal

Airness gives the owners of Maven-built software projects whose code AI agents write a harness they inherit from one parent: it declares and verifies the toolchain that develops and builds the project, and enforces `README-guideline-software-project.adoc` for the project's technology stack, so changes can merge without human code review.

## Project Structure & Module Organization

Airness is a Maven multi-module build harness that builds with exactly the Temurin JDK 25 build and the Maven release `.airness/toolchain.properties` pins, which the `toolchain` goal checks at the start of every build. The root `pom.xml` aggregates `airness-annotations` (shared annotations), `airness-config` (Checkstyle, PMD, SpotBugs, and formatter rules), `airness-error-prone` (compiler-side rules that need resolved types), `airness-governance` (repository checks), `airness-maven-plugin` (Maven goals), `airness-spring-evidence` (test-scope Spring Boot runtime evidence, the listener that fails a Spring test on a server error it did not declare, and the count of the SQL statements each page runs, which the browser sweep reads from the copy of the application it launches), `airness-web-evidence` (test-scope accessibility auditing of a rendered page), `airness-network-guard` (the test-scope host name resolver that keeps a consumer's tests on their machine), `airness-parent` (the generic parent with the repository rules), `airness-parent-java` (the parent a Java project inherits, adding the Java rules), `airness-parent-spring-boot` (the parent a Spring Boot project inherits instead), `airness-parent-node` (the parent a JS/TS module inherits), `airness-node` (the npm package `@airness/node`: the JS/TS gates, their analyzer configurations and the pinned analyzers, written in TypeScript under `airness-node/src`), `airness-assets` (managed files), and `airness-starters` (the starter projects `airness:new` makes an application from, each the project-owned part of a working application, with `pom.xml`, `package.json`, `compose.yaml`, `.gitignore`, `.dockerignore` and `AGENTS.md` stored under an added `.fixture` suffix, and `shared`, the files every starter carries alike, such as the `guideline-review` agent skill, stored once under the same suffix as copies of the repository's own files, which `airness:new` writes into every application after its starter). Production and unit-test code follow Maven conventions under `src/main/java` and `src/test/java`. `airness-it` tests the installed harness as a consumer, after every other module: Default verification builds and checks it, and only Extended verification runs it. Documentation lives in root-level AsciiDoc files; CI definitions are under `.github/workflows`.

The root `pom.xml` also aggregates the Payload stack: `airness-payload-assets` (the Payload managed files and generated-file declarations), `airness-parent-payload` (the parent a Payload CMS module inherits) and `airness-payload-node` (the npm package `@airness/payload`: the Payload gates, under `airness-payload-node/src`). The Payload stack is named in the core only at the registration points `StackConfinementTest` lists; keep any other core change generic. To remove the stack, only delete, so that no text is added, moved or reworded: delete every path the stack-path list of `StackConfinementTest` names; at every registration point that test lists, delete what names the stack, its lines, sentences and list elements, each element with the separator that sets it apart; delete by hand the deny rules of `airness-payload-node` in `.claude/settings.json`, because `mvn airness:assets-sync` adds missing rules and never removes one; finally delete every entry of the stack-path and registration lists of `StackConfinementTest`, with the line breaks around them, and the names only those entries read, which leaves both lists as `List.of()`. The generic uses that test lists stay.

A stack layer above the node layer joins the node gates through the `airness.layer` block of its own npm package, read from the copy a member resolves and only for the layer packages `@airness/node` names, never from the member itself. Besides defaults for the node project settings, the block names: `imageProbes`, the paths the `image` gate asks a booted image for beside the origin; `e2eSpecs`, a package directory whose compiled `*.e2e.spec.js` files `e2e` runs as a Playwright project of the layer's own; `eslint`, an export whose configuration starts with the blocks of `@airness/node/eslint` and adds the layer's own, composed in `@airness/node/eslint-layered`, which refuses a block that turns a node rule off, lowers it, replaces its options with ones that don't extend them, ignores files for every block, or sets anything but files, ignores, plugins and rules, except the relaxations `@airness/node` lists for that layer; `productionEntries`, the files its framework runs in production of its own accord, which both `knip` runs count as entry points; `knipConfigPlugins`, the knip plugins the production run turns off because they read one of those entries as a tool's configuration; `analysisEnvironment`, the inert placeholders under `defaults`, extended by the `analysisEnv` map under the member's `package.json` key that `projectSettings` names, which let a framework configuration load under knip; `browser`, an export that supplies `scanRootSelectors`, the roots of a custom view the browser scanner judges; and `securityOverrides`, the layer's approved security replacements. A seam value of the wrong shape, an export the layer doesn't have, or a specification directory holding no specification fails the gate.

## Build, Test, and Development Commands

### Commands

- `sh .airness/toolchain.sh install` installs the JDK and Maven that `.airness/toolchain.properties` pins. Run every command below with that toolchain, through `sh .airness/toolchain.sh run <command>` or in a shell where `eval "$(sh .airness/toolchain.sh env)"` activated it.
- Only this repository's build holds each toolchain pin to its publisher's releases, and a pin two newer release lines behind fails.
- `mvn airness:toolchain-refresh`, which runs in this repository alone, moves every tool of the toolchain manifest asset to the newest release of its line, the Temurin feature, the major release of Maven, Node, pnpm, OpenTofu and Docker, the year of Ubuntu, and rewrites its release, addresses and checksums, and moves the dev container's Dockerfile asset to today's snapshot of the Ubuntu archive, with every package it pins at the highest version that snapshot holds. When OpenTofu moved, name the image of the same release in the `opentofu.image` property of the root `pom.xml`, which `SelfToolchainVersionsTest` holds to the manifest. Then change the image tag in the `devcontainer.json` asset, install `airness-assets`, run `mvn airness:assets-sync`, and run `mvn airness:devcontainer-inventory`, which builds the image and writes the list of its packages, `airness-assets/src/main/resources/airness/devcontainer/inventory.json`, which this repository's Extended verification alone looks up in OSV, so that a published fix fails the build until a refresh holds it; a governed repository never looks it up. `SelfDevelopmentContainerImageTest` holds the list to the image the configuration names. Install `airness-assets` again so the plugin reads the new list. Extended verification then fails on every finding of the new image that no fix answers: assess each in `airness-assets/src/main/resources/airness/devcontainer/suppressions.xml` with notes that say why the build doesn't reach it, and remove each entry the build reports as excusing nothing.
- `npx @devcontainers/cli@0.93.0 up --workspace-folder .` builds and starts the development container under `.devcontainer`, which holds that toolchain, Docker and the system libraries the browser needs, and `npx @devcontainers/cli@0.93.0 exec --workspace-folder . <command>` runs a command below in it, as CI runs every one. Its files are managed copies of the generic assets under `airness-assets`, which every governed repository receives, so edit the assets and run `mvn airness:assets-sync`. Its image is tagged with the digest of the two toolchain files, `.devcontainer/Dockerfile` and `.devcontainer/start-docker.sh`, so change that tag in the `devcontainer.json` asset whenever one of them changes; `SelfDevelopmentContainerImageTest` names the digest.
- `mvn clean install` runs Default verification, reports stable updates across the complete parent chain, and installs all reactor modules for consumer tests into this clone's own local Maven repository, which Local Harness Builds below describes. The integration suite installs its node fixtures from `registry.npmjs.org`.
- Create each parallel worktree beside the clone, for example `git worktree add ../airness-<name>`, never inside it: the harness reads every project file beneath the repository root, so a worktree under `.claude/worktrees` fails the main clone's build.
- `sh airness-it/promote.sh` copies every `eu.ciechanowiec` artifact this clone installed whose name starts with `airness` into `~/.m2/repository`, which governed projects build against, and refuses when the clone installed nothing. Run it only while no governed project builds. One promotion runs at a time; a second waits, and a lock a killed promotion left is reported for removal, never taken over.
- `mvn clean install -Pextended` runs Extended verification, which ends with the consumer suite of `airness-it`: each test makes isolated consumer projects outside the clone and asserts the verdict and messages a consumer receives. `mvn -Pextended -pl airness-it verify -Dgroups=<domains>` runs only the domains a JUnit tag expression names, against installed artifacts; it is a partial run, and the complete verdict still requires the full command. The domains are `maven`, `templates`, `stylesheets`, `repository`, `spring`, `containers`, `node`, `analysis`, `scanners`, `payload` (the Payload stack against a real Payload application and an isolated PostgreSQL, and the application `airness:new` makes from the stack's starter, both needing Docker), `starters` (an application `airness:new` makes from each starter outside a stack passes Extended verification, which needs Docker), `browser`, `browser-visual` (the repaired visual pages pass the sweep, with the scaffold and delta-profile cases that share their fixture), `browser-defects` (the planted defects of the visual pages fail the sweep with every finding `airness-it/browser-findings.txt` lists) and `browser-evidence` (motion, ancestor clipping, missing-page layouts and completed project scans, which also run in the browser domain). The two visual sweeps and the Extended verification of each starter are the longest cases, so each sits in a group that CI runs on a machine apart from the others.
- `sh airness-it/node.sh <script>` runs a diagnostic script with the Node of the toolchain.

### Local Harness Builds

A governed project that names a SNAPSHOT Airness parent resolves it from `~/.m2/repository`. Clones of this repository installing there would replace each other's harness under one version, and a build starting during another clone's install would read a harness mixed from both. Each clone therefore installs into a local repository of its own: in this repository alone, the pinned `.mvn/maven.config` ends with two lines no governed project receives, which `mvn airness:assets-sync` writes here and the asset check requires here and refuses elsewhere:

```text
-Dmaven.repo.local=${user.home}/.m2/clones${session.rootDirectory}
-Dmaven.repo.local.tail=${user.home}/.m2/repository
```

A clone at `/work/airness` installs into `~/.m2/clones/work/airness` and reads the shared repository behind it as a read-only tail, so it downloads nothing the shared one holds. The consumer suite hands the clone's repository, with the tail, to every consumer fixture in `MAVEN_ARGS`, because a fixture builds outside the clone and reads no `.mvn/maven.config`, and `airness-it/promote.sh` asks Maven for it. `-Dmaven.repo.local` in `MAVEN_ARGS` moves the repository for Maven and that script alike, and `MAVEN_REPO_LOCAL` names one to the script alone.

## Coding Style & Naming Conventions

Prefer focused classes and explanatory Javadoc for public APIs.

Every scanner the harness runs reports findings with an exit code that none of its failures and no failure of Docker uses, set by a flag where the scanner's default code is shared, because report-only mode only warns about findings and must still fail a broken scan. The check's test asserts the flag, and `DockerCheckExitCodesTest` holds every Docker check to the rule.

`README.adoc` explains the mechanisms and concepts of Airness to people, juniors included, and leaves exact rules to the agent guides, which hold every detail an agent needs. It follows `README-guideline-writing.adoc`, passes `adocent lint README.adoc`, links each technology it names to that technology's official site at its first mention in every paragraph, list item and table cell, and changes in the same change as a mechanism it describes. Its diagrams are draw.io PNG files under `.adocent/resources/visuals` that carry their editable source: edit them in draw.io and export them with the diagram embedded again.

## Testing Guidelines

Airness tests use JUnit Jupiter. Name test classes `*Test` and methods as descriptive behaviors, for example `rejectsATrailingPeriod`. Each npm package module, `airness-node` and `airness-payload-node`, tests with Vitest under its own tests directory, importing sources through the `@/` alias. Add regression coverage beside the changed module. The tests of a rule, gate or check that recognizes a construct cover each equivalent spelling the language or library allows for it, for example JUnit and AssertJ assertions, `req.payload` and a destructured `{ payload }`, `String.format` and `formatted`, `&&` and `||` around an `instanceof`. Self-coverage includes every governance class and every non-Mojo Maven-plugin support class.

## Commit & Pull Request Guidelines

Pull requests should explain intent, list verification performed, link relevant issues, and call out rule, workflow, or generated-asset changes; include screenshots only for documentation rendering changes.
