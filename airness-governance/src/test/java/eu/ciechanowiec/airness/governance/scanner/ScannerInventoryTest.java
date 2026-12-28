package eu.ciechanowiec.airness.governance.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.GitFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class ScannerInventoryTest {

    @Test
    void includesNewScriptsAndIgnoresBuildOutput() {
        Path root = new GitFixture("scanner-inputs")
            .write(".gitignore", "target/\n")
            .write("scripts/first.sh", "#!/bin/sh\nprintf '%s\\n' ready\n")
            .write("bin/second", "#!/usr/bin/env bash\nprintf '%s\\n' ready\n")
            .write("library.ksh", "print ready\n")
            .write("target/ignored.sh", "exit 1\n")
            .write("notes.md", "Prose is not a script.\n")
            .root();
        ScannerInventory inventory = new ScannerInventory(root);
        assertEquals(
            List.of("bin/second", "library.ksh", "scripts/first.sh"),
            inventory.scripts().stream().map(root::relativize).map(Path::toString).toList()
        );
        assertEquals(List.of(), inventory.problems());
    }

    @Test
    void rejectsNativeOverridesAndSourceSuppressions() {
        Path root = new GitFixture("scanner-bypasses")
            .write("nested/.checkov.yml", "soft-fail: true\n")
            .write("script.sh", "#!/bin/sh\n# shellcheck disable=SC2086\necho $value\n")
            .write("main.tf", "# checkov:skip=CKV_AWS_20: pretend this is safe\n")
            .write("pod.yaml", "metadata:\n annotations:\n  checkov.io/skip1: hidden\n")
            .root();
        List<String> problems = new ScannerInventory(root).problems();
        assertEquals(4, problems.size(), problems.toString());
        assertTrue(problems.stream().allMatch(problem -> problem.contains("Airness")));
    }

    @Test
    void rejectsContainerAndWorkflowLinterOverrides() {
        Path root = new GitFixture("scanner-linter-bypasses")
            .write(".hadolint.yaml", "ignored:\n  - DL3008\n")
            .write(".github/actionlint.yaml", "paths:\n  .github/workflows/**/*.yml:\n    ignore: ['.*']\n")
            .write("Dockerfile", "FROM alpine:3.22\n# hadolint ignore=DL3018\nRUN apk add curl\n")
            .write("app.Dockerfile", "# hadolint global ignore=DL3006\nFROM alpine:3.22\n")
            .root();
        List<String> problems = new ScannerInventory(root).problems();
        assertEquals(4, problems.size(), problems.toString());
        assertTrue(problems.stream().allMatch(problem -> problem.contains("Airness")), problems.toString());
    }

    @Test
    void rejectsAZizmorIgnoreCommentWhereverItStandsOnALine() {
        Path root = new GitFixture("scanner-zizmor-bypasses")
            .write("zizmor.yml", "rules: {}\n")
            .write(".github/workflows/ci.yml", "on: pull_request_target # zizmor: ignore[dangerous-triggers]\n")
            .write(".github/workflows/own-line.yaml", "# zizmor:ignore[artipacked, bot-conditions] trusted\non: push\n")
            .write(".github/workflows/zizmor.yml", "# zizmor reads this workflow, and we ignore nothing\non: push\n")
            .root();
        List<String> problems = new ScannerInventory(root).problems();
        assertEquals(
            List.of(".github/workflows/ci.yml", ".github/workflows/own-line.yaml", "zizmor.yml"),
            problems.stream().map(problem -> problem.substring(0, problem.indexOf(':'))).toList(),
            "a comment that only names zizmor silences nothing"
        );
    }

    @Test
    void acceptsAWorkflowNamedLikeTheActionlintConfiguration() {
        Path root = new GitFixture("scanner-actionlint-workflow")
            .write(".github/workflows/actionlint.yml", "on: push\njobs: {}\n")
            .write("docs/actionlint.yaml", "paths: {}\n")
            .root();
        assertEquals(
            List.of(), new ScannerInventory(root).problems(),
            "actionlint reads its configuration only from the .github directory itself"
        );
    }

    @Test
    void leavesQuotedDocumentationAndNonShellSourcesAlone() {
        Path root = new GitFixture("scanner-quotes")
            .write("README.md", "# shellcheck disable=all\n")
            .write("Fixture.java", "# checkov:skip=CKV_AWS_20\n")
            .write("run.sh", "#!/bin/sh\n# shellcheck shell=sh\nprintf '%s\\n' ready\n")
            .root();
        assertEquals(List.of(), new ScannerInventory(root).problems());
    }

    @Test
    @SneakyThrows
    void passesOverLinksWithinTheCommittedTreeWithoutFollowingThem() {
        Path root = new GitFixture("scanner-link")
            .write("real.sh", "#!/bin/sh\nexit 0\n")
            .write("shared/guide/SKILL.md", "# Guide\n")
            .root();
        Files.createSymbolicLink(root.resolve("link.sh"), Path.of("real.sh"));
        Files.createDirectories(root.resolve("agent"));
        Files.createSymbolicLink(root.resolve("agent/guide"), Path.of("../shared/guide"));
        ScannerInventory inventory = new ScannerInventory(root);
        assertEquals(List.of(), inventory.problems(), "a link to a committed file or directory is no problem");
        assertEquals(
            List.of("real.sh", "shared/guide/SKILL.md"),
            inventory.files().stream().map(root::relativize).map(Path::toString).sorted().toList(),
            "only regular files are scanner inputs, so what a link leads to is scanned as itself"
        );
        assertEquals(
            List.of("real.sh"), inventory.scripts().stream().map(root::relativize).map(Path::toString).toList()
        );
    }

    @Test
    @SneakyThrows
    void rejectsLinksThatWouldPutUnselectedInputBeforeAScanner() {
        Path outside = Files.createTempFile("scanner-outside", ".sh");
        Path root = new GitFixture("scanner-link-out")
            .write(".gitignore", "target/\n")
            .write("target/generated.sh", "#!/bin/sh\nexit 1\n")
            .root();
        Files.createSymbolicLink(root.resolve("dangling.sh"), Path.of("missing.sh"));
        Files.createSymbolicLink(root.resolve("outside.sh"), outside);
        Files.createSymbolicLink(root.resolve("ignored.sh"), Path.of("target/generated.sh"));
        List<String> problems = new ScannerInventory(root).problems();
        assertEquals(
            List.of("dangling.sh", "ignored.sh", "outside.sh"),
            problems.stream().map(problem -> problem.substring(0, problem.indexOf(':'))).toList(),
            "a dangling link, one leaving the repository and one to an ignored file are each refused"
        );
        assertTrue(problems.stream().allMatch(problem -> problem.contains("symbolic link")));
    }
}
