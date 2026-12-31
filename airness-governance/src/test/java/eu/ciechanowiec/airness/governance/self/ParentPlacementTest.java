package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.ProjectFiles;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Which parent binds which rule, written out so that moving a rule between them is a visible decision.
 *
 * <p>The generic parent carries what makes sense in a repository with no code, and the Java parent adds
 * what needs Java. A binding moved from one file to the other leaves every consumer of the Java parent
 * with the same effective build, so no other test notices, while a repository on the generic parent alone
 * silently gains or loses the rule. Each entry is a bound plugin and goal, or a bound plugin alone where it
 * runs through its packaging defaults, read from the builds and profiles but not from pluginManagement.
 */
class ParentPlacementTest {

    private static final String AIRNESS_PLUGIN = "airness-maven-plugin";
    private static final String AIRNESS = AIRNESS_PLUGIN + ':';
    private static final String PROFILE = "profile";

    @Test
    void bindsOnlyRepositoryRulesInTheGenericParent() {
        Set<String> expected = new TreeSet<>(
            Stream.concat(
                Stream.of(
                    "action-freshness", "action-runtimes", "actions", "assets-check", "azure-pipelines", "blocklist",
                    "build-inputs", "build-practices",
                    "checkov", "commit-history", "commit-typography", "completion-order", "compose-isolation",
                    "container-hardening", "data-files",
                    "dependency-freshness", "docker", "dockerfile-upgrades", "editorconfig", "encoding",
                    "entry-files",
                    "environment",
                    "harness-registry", "ignore-patterns", "image-assets", "indentation", "instruction-references",
                    "jq", "jq-conditions",
                    "license-metadata",
                    "linear-history", "markdown",
                    "module-complete",
                    "node-dependencies", "node-format", "node-gate", "node-projects", "npm-dependencies",
                    "npm-vulnerabilities", "opentofu",
                    "owned-file-denial", "plugin-inputs", "project-settings",
                    "publication-content", "publication-metadata", "repository-policy", "require-full-history",
                    "require-online", "require-report-browser", "required-profiles", "runner-images", "scan-secrets",
                    "shellcheck", "shipped-packages", "skills", "provenance", "third-party-notices", "toolchain",
                    "tree-snapshot", "tree-verify", "typography", "version-agreement", "zizmor",
                    /*
                     * Java goals bound here only for their position: a child parent's verify executions run
                     * after module-complete, which this file binds last. Each skips a module with no archive or no
                     * production Java to read.
                     */
                    "coverage-evidence", "artifact-content", "shipped-sbom"
                ).map(AIRNESS::concat),
                Stream.of(
                    "adocent-maven-plugin:lint", "dependency-check-maven", "dependency-check-maven:check",
                    "license-maven-plugin:add-third-party", "maven-enforcer-plugin:enforce"
                )
            ).toList()
        );
        assertEquals(expected, bound(ProjectFiles.parentPom()));
    }

    @Test
    void bindsTheJavaRulesInTheJavaParent() {
        Set<String> expected = new TreeSet<>(
            Stream.concat(
                Stream.of(
                    "assertions", "build-inputs", "comment-prose", "compiler-parameters", "coverage-exclusions",
                    "javadoc-links",
                    "message-parity", "package-cycles", "package-size", "prepare-test-evidence",
                    "project-structure", "source-formatting",
                    "stylesheet-selectors", "template-calls", "template-expressions", "template-fragments",
                    "template-inline", "template-links", "template-output", "template-parse", "template-reach",
                    "template-replacements", "template-scope", "unused-classes", "web-accessibility",
                    "web-interface"
                ).map(AIRNESS::concat),
                Stream.of(
                    "jacoco-maven-plugin:check", "jacoco-maven-plugin:prepare-agent", "jacoco-maven-plugin:report",
                    "maven-checkstyle-plugin:check", "maven-compiler-plugin", "maven-dependency-plugin:analyze-only",
                    "maven-dependency-plugin:properties", "maven-pmd-plugin:check", "maven-pmd-plugin:cpd-check",
                    "maven-surefire-plugin", "prettier-maven-plugin:${airness.prettier.goal}",
                    "spotbugs-maven-plugin:check"
                )
            ).toList()
        );
        assertEquals(expected, bound(ProjectFiles.javaParentPom()));
    }

    @Test
    void bindsNothingInTheNodeParent() {
        assertEquals(Set.of(), bound(ProjectFiles.nodeParentPom()));
    }

    @Test
    void makesTheModuleItselfTheNodeProjectInTheNodeParent() {
        assertEquals(
            List.of("."),
            ProjectFiles.descendants(ProjectFiles.document(ProjectFiles.nodeParentPom()), "airness.node.projects")
                .map(Element::getTextContent)
                .map(String::strip)
                .toList(),
            "the node parent changes one default: the module's own directory is its node project"
        );
    }

    @Test
    void bindsEveryNodeGateOnceInTheGenericParent() {
        List<String> gates = ProjectFiles.descendants(ProjectFiles.document(ProjectFiles.parentPom()), "execution")
            .filter(ParentPlacementTest::runsNodeGate)
            .map(ParentPlacementTest::idAtPhase)
            .toList();
        assertEquals(
            List.of(
                "node-gate-npm-inventory@prepare-package", "node-gate-wiring@process-test-classes",
                "node-gate-biome@process-test-classes", "node-gate-css@process-test-classes",
                "node-gate-types@prepare-package", "node-gate-oxlint@prepare-package",
                "node-gate-eslint@prepare-package", "node-gate-source-rules@prepare-package",
                "node-gate-config-refs@prepare-package", "node-gate-javascript-allowlist@prepare-package",
                "node-gate-tailwind-tokens@prepare-package", "node-gate-arch@prepare-package",
                "node-gate-type-coverage@prepare-package", "node-gate-knip@prepare-package",
                "node-gate-generated@prepare-package", "node-gate-install-scripts@prepare-package",
                "node-gate-tests@prepare-package", "extended:node-gate-browser-image@process-classes",
                "extended:node-gate-npm-sbom@prepare-package",
                "extended:node-gate-build@post-integration-test", "extended:node-gate-bundle@post-integration-test",
                "extended:node-gate-e2e@post-integration-test", "extended:node-gate-image@post-integration-test"
            ),
            gates,
            "wiring judges the harness, and Biome and the stylesheets the shape of the sources, before the tests "
                + "run, so a reformatting fails in seconds; npm-inventory writes evidence the package-phase policies "
                + "read, and the other Default gates follow in prepare-package, the static ones first and tests "
                + "last, so they fail before the slower phases run, and the Extended ones only in its profile, before "
                + "verify, since a profile's verify executions would follow module-complete"
        );
    }

    @Test
    void namesWhatABuiltApplicationShipsBetweenItsBuildAndItsImage() {
        List<String> executions = ProjectFiles.descendants(ProjectFiles.document(ProjectFiles.parentPom()), "execution")
            .filter(execution -> Xml.text(execution, "phase").isPresent()).map(ParentPlacementTest::idAtPhase).toList();
        int shipped = executions.indexOf("extended:airness-shipped-packages@post-integration-test");
        assertEquals(
            List.of(
                "extended:node-gate-build@post-integration-test", "extended:node-gate-bundle@post-integration-test"
            ),
            List.of(executions.get(shipped - 1), executions.get(shipped + 1)),
            "only the build tells what ships, and the image takes the notices this goal writes"
        );
    }

    @Test
    void endsEveryVerifyPhaseWithModuleCompletion() {
        List<String> verify = Stream.of(
            ProjectFiles.rootPom(), ProjectFiles.parentPom(), ProjectFiles.javaParentPom(),
            ProjectFiles.parentPom().resolveSibling("../airness-parent-spring-boot/pom.xml").normalize(),
            ProjectFiles.nodeParentPom()
        ).flatMap(pom -> ProjectFiles.descendants(ProjectFiles.document(pom), "execution"))
            .filter(execution -> Xml.text(execution, "phase").map("verify"::equals).orElse(false))
            .map(ParentPlacementTest::idAtPhase)
            .toList();
        assertEquals(
            List.of(
                "airness-coverage-evidence@verify", "airness-governance@verify",
                "airness-shipped-sbom@verify", "airness-artifact@verify", "airness-module-complete@verify",
                "airness-coverage-report@verify",
                "airness-coverage-check@verify"
            ),
            verify,
            "a profile's and a child parent's airness executions in verify run after every one the generic build "
                + "binds, so only that build binds the plugin in verify, ending with module-complete; the JaCoCo "
                + "plugin precedes it, and signing binds to no verify execution at all"
        );
    }

    /**
     * Inheritance can put the signing plugin ahead of airness-maven-plugin, so a signature written in verify could
     * precede shipped-sbom, which rewrites the attached SBOM there, and Central would refuse the signature. Only a
     * later phase keeps signing after every file is final, whatever order a consumer's parent chain merges.
     */
    @Test
    void signsInInstallAfterEveryFileIsFinal() {
        List<String> signing = ProjectFiles.descendants(ProjectFiles.document(ProjectFiles.rootPom()), "execution")
            .filter(
                execution -> ProjectFiles.descendants(execution, "goal")
                    .anyMatch(goal -> "sign".equals(goal.getTextContent().strip()))
            ).map(ParentPlacementTest::idAtPhase)
            .toList();
        assertEquals(
            List.of("release:sign-artifacts@install"), signing,
            "the release signs in install, the first phase after verify finished every file it publishes"
        );
    }

    private static boolean runsNodeGate(Element execution) {
        return ProjectFiles.descendants(execution, "goal")
            .anyMatch(goal -> "node-gate".equals(goal.getTextContent().strip()));
    }

    private static String idAtPhase(Element execution) {
        return profileOf(execution).map(profile -> profile + ':').orElse("")
            + Xml.text(execution, "id").orElseThrow() + '@' + Xml.text(execution, "phase").orElseThrow();
    }

    private static Optional<String> profileOf(Node node) {
        return Optional.ofNullable(node.getParentNode()).flatMap(
            parent -> parent instanceof Element element && PROFILE.equals(element.getTagName())
                ? Xml.text(element, "id")
                : profileOf(parent)
        );
    }

    private static Set<String> bound(Path pom) {
        return plugins(ProjectFiles.document(pom))
            .flatMap(ParentPlacementTest::entries)
            .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Stream<Element> plugins(Element from) {
        return ProjectFiles.elementChildren(from)
            .filter(child -> !"pluginManagement".equals(child.getTagName()))
            .flatMap(
                child -> "plugin".equals(child.getTagName()) ? Stream.of(child) : plugins(child)
            );
    }

    private static Stream<String> entries(Element plugin) {
        String artifact = Xml.text(plugin, "artifactId").orElseThrow();
        List<String> goals = ProjectFiles.descendants(plugin, "goal")
            .map(Element::getTextContent)
            .map(String::strip)
            .toList();
        return goals.isEmpty() ? Stream.of(artifact) : goals.stream().map(goal -> artifact + ':' + goal);
    }
}
