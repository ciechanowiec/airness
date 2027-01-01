package eu.ciechanowiec.airness.it.scanners;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import lombok.SneakyThrows;
import lombok.experimental.UtilityClass;

/**
 * The consumer that carries a planted defect for every generic repository rule: image integrity, environment
 * coherence, hosted runner images, agent documentation references, skill manifests, Markdown documents, owned-file
 * denial, compose isolation, container hardening, container definitions and workflows. None of the defects reads what
 * another rule reads, so one report-only build up to the Extended scanners reports them all, and one enforcing Default
 * build proves that the findings fail the build.
 */
@UtilityClass
final class GenericRuleFixtures {

    // The PNG signature without a single chunk after it.
    private static final String TRUNCATED_PNG = "89504e470d0a1a0a";

    private static final String BROKEN_COMPOSE = """
        services: not-a-mapping
        """;

    private static final String COMPOSE = """
        services:
          database:
            image: postgres:17.5
            container_name: shared-database
            privileged: true
            ports:
              - "5432:5432"
            environment:
              POSTGRES_PASSWORD: ${DB_PASSWORD}
              CACHE_TOKEN: shared
        """;

    private static final String MISSING_GUIDE = """

        Read `docs/missing-guide.md` before changing the build.
        """;

    private static final String SETTINGS = """
        {"permissions": {"deny": ["Edit(.editorconfig)"]}, "enabledPlugins": {"Release_Notes@example": true}}
        """;

    private static final String SKILL = """
        # Release notes

        Drafts release notes.
        """;

    private static final String GUIDE = """
        # Guide

        This paragraph is cut
        across two lines and links to [the setup](setup.md).
        """;

    private static final String DOCKERFILE = """
        FROM alpine:3.22
        USER 65532
        RUN apk add curl
        ARG NPM_TOKEN
        """;

    private static final String WORKFLOW = """
        name: 'Greeting'
        on: push
        permissions:
          contents: read
        jobs:
          greet:
            runs-on: ubuntu-latest
            steps:
              - run: echo "${{ github.no_such_property }}"
        """;

    private static final String INSECURE_WORKFLOW = """
        name: 'Label'
        on: pull_request_target
        jobs:
          label:
            if: github.actor == 'dependabot[bot]'
            runs-on: ubuntu-26.04
            steps:
              - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
          greet:
            uses: ./.github/workflows/ci.yml
            secrets: inherit
        """;

    private static final String BROAD_WORKFLOW = """
        name: 'Read'
        on: push
        permissions: read-all
        jobs:
          read:
            runs-on: ubuntu-26.04
            steps:
              - run: echo read
        """;

    private static final String CHECKOUT_ACTION = """
        name: 'Checkout'
        description: 'Checks the sources out.'
        runs:
          using: composite
          steps:
            - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
        """;

    /**
     * The report-only build up to the Extended scanners, run on first use, before the enforcing one.
     *
     * @return the finished build
     */
    static Execution batch() {
        return Run.BATCH;
    }

    /**
     * The enforcing Default build, run on first use, after the report-only one.
     *
     * @return the finished build
     */
    static Execution enforced() {
        return Run.ENFORCED;
    }

    private static final class Run {

        private static final Consumer CONSUMER = truncatedImage(Consumer.copy("generic-rules"))
            .write("broken/compose.yaml", BROKEN_COMPOSE)
            .write("compose.yaml", COMPOSE)
            .edit("AGENTS.md", instructions -> instructions + MISSING_GUIDE)
            .write(".claude/settings.json", SETTINGS)
            .write(".agents/skills/Release_Notes/SKILL.md", SKILL)
            .write("docs/skills-lock.json", "{}\n")
            .write("docs/guide.md", GUIDE)
            .write("Dockerfile", DOCKERFILE)
            .write(".github/workflows/ci.yml", WORKFLOW)
            .write(".github/workflows/label.yml", INSECURE_WORKFLOW)
            .write(".github/workflows/read.yml", BROAD_WORKFLOW)
            .write(".github/actions/checkout/action.yml", CHECKOUT_ACTION);
        private static final Execution BATCH = discarded(
            CONSUMER.maven("generic_batch", "clean", "prepare-package", "-Pextended", "-Dairness.enforce=false")
        );
        private static final Execution ENFORCED = CONSUMER.maven("generic_enforced", "clean", "verify");

        @SneakyThrows
        private static Consumer truncatedImage(Consumer consumer) {
            Path image = consumer.directory().resolve("public/broken.png");
            Files.createDirectories(image.getParent());
            Files.write(image, HexFormat.of().parseHex(TRUNCATED_PNG));
            return consumer;
        }

        private static Execution discarded(Execution execution) {
            ScannerEvidence.discard(execution);
            return execution;
        }
    }
}
