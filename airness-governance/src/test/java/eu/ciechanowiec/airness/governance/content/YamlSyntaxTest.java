package eu.ciechanowiec.airness.governance.content;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Located;
import java.util.List;
import org.junit.jupiter.api.Test;

class YamlSyntaxTest {

    @Test
    void passesAValidDocument() {
        String text = """
            name: Build
            on:
              push:
                branches: [main]
            jobs:
              build:
                runs-on: ubuntu-26.04
                steps:
                  - uses: actions/checkout@v7
                  - run: mvn verify
            """;
        assertEquals(List.of(), YamlSyntax.problems(text));
    }

    @Test
    void namesAKeyRepeatedAtTheTopLevelWithBothLines() {
        String text = """
            name: Build
            on: push
            name: Release
            """;
        assertEquals(
            List.of(new Located<>(3, "duplicate key \"name\", first given at line 1")), YamlSyntax.problems(text)
        );
    }

    @Test
    void namesAKeyRepeatedInANestedMapping() {
        String text = """
            spring:
              datasource:
                url: jdbc:postgresql://localhost/app
                username: app
                url: jdbc:postgresql://localhost/other
            """;
        assertEquals(
            List.of(new Located<>(5, "duplicate key \"url\", first given at line 3")), YamlSyntax.problems(text)
        );
    }

    @Test
    void namesAKeyRepeatedInAMappingOfAList() {
        String text = """
            steps:
              - name: Checkout
                uses: actions/checkout@v7
              - name: Build
                run: mvn verify
                name: Test
            """;
        assertEquals(
            List.of(new Located<>(6, "duplicate key \"name\", first given at line 4")), YamlSyntax.problems(text)
        );
    }

    @Test
    void namesAKeyRepeatedInAFlowMapping() {
        String text = """
            matrix: {os: linux, java: 25, os: mac}
            """;
        assertEquals(
            List.of(new Located<>(1, "duplicate key \"os\", first given at line 1")), YamlSyntax.problems(text)
        );
    }

    @Test
    void readsAQuotedKeyAsThePlainKeyItSpells() {
        String text = """
            "on": push
            'name': Build
            on: pull_request
            name: Release
            """;
        assertEquals(
            List.of(
                new Located<>(3, "duplicate key \"on\", first given at line 1"),
                new Located<>(4, "duplicate key \"name\", first given at line 2")
            ),
            YamlSyntax.problems(text)
        );
    }

    @Test
    void passesTheSameKeyInSiblingMappingsAndSeparateDocuments() {
        String text = """
            ---
            services:
              app: {image: app}
              db: {image: postgres}
            ---
            services:
              app: {image: other}
            """;
        assertEquals(List.of(), YamlSyntax.problems(text));
    }

    @Test
    void namesARepeatedKeyInALaterDocument() {
        String text = """
            name: first
            ---
            name: second
            name: third
            """;
        assertEquals(
            List.of(new Located<>(4, "duplicate key \"name\", first given at line 3")), YamlSyntax.problems(text)
        );
    }

    @Test
    void passesAnAliasToAnAnchorAndAMergeThatOverridesAKey() {
        String text = """
            defaults: &defaults
              image: app
              restart: always
            services:
              app:
                <<: *defaults
                image: app-debug
              worker: *defaults
            """;
        assertEquals(List.of(), YamlSyntax.problems(text));
    }

    @Test
    void namesARepeatedKeyOfAnAnchoredMappingOnceAtItsAnchor() {
        String text = """
            defaults: &defaults
              image: app
              image: other
            first: *defaults
            second: *defaults
            """;
        assertEquals(
            List.of(new Located<>(3, "duplicate key \"image\", first given at line 2")), YamlSyntax.problems(text)
        );
    }

    @Test
    void namesAnAliasToAnUndefinedAnchor() {
        String text = """
            services:
              app:
                image: app
              worker: *missing
            """;
        assertEquals(List.of(new Located<>(4, "found undefined alias missing")), YamlSyntax.problems(text));
    }

    @Test
    void namesAnAliasToAnAnchorOfAnEarlierDocument() {
        String text = """
            base: &base {image: app}
            ---
            app: *base
            """;
        assertEquals(List.of(new Located<>(3, "found undefined alias base")), YamlSyntax.problems(text));
    }

    @Test
    void carriesATagOnlyItsToolKnows() {
        String text = """
            services:
              app:
                ports: !reset []
                environment: !override
                  MODE: test
            """;
        assertEquals(List.of(), YamlSyntax.problems(text));
    }

    @Test
    void namesAMalformedDocumentAtTheLineOfItsError() {
        String text = """
            jobs:
              build:
                runs-on: ubuntu-26.04
               steps: []
            """;
        assertEquals(List.of(4), YamlSyntax.problems(text).stream().map(Located::line).toList());
    }

    @Test
    void namesAnUnclosedFlowSequence() {
        String text = """
            branches: [main, release
            """;
        assertEquals(1, YamlSyntax.problems(text).size(), () -> YamlSyntax.problems(text).toString());
    }

    @Test
    void passesAnEmptyTextAndAFileOfComments() {
        assertEquals(List.of(), YamlSyntax.problems(""));
        assertEquals(List.of(), YamlSyntax.problems("# nothing yet\n"));
    }
}
