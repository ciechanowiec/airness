package eu.ciechanowiec.airness.governance.maven;

import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.Xml;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Rejects raw pom declarations that would weaken the effective inherited harness model.
 *
 * <p>The raw model is intentionally checked instead of only the active effective model. An override in
 * an inactive profile is still a dormant bypass, and the effective model loses the information that a
 * value came from the child rather than from Airness. Ordinary extension-plugin configuration remains
 * available. Only fields that select, skip, or replace Airness checks are protected.
 *
 * <p>A banned group is the one rule here that rejects a tool rather than a bypass. Airness ran mutation
 * analysis once and stopped, because the accepted-survivor baseline it needs costs per-mutant
 * bookkeeping whose verdicts turn on how loaded the machine was. A project that reintroduces the tool
 * reintroduces that cost into a harness with nothing to read its report, so the declaration is refused
 * where it is written rather than left to fail later with a report nobody consumes.
 */
@UtilityClass
public final class MavenModelPolicy {

    // The two environment variables name the Git configuration every test reads, the managed one alone, so a
    // child that set either would hand its tests a machine's hooks, signing and ignore files back.
    private static final Set<String> TEST_CONFIGURATION = Set.of(
        "GIT_CONFIG_GLOBAL", "GIT_CONFIG_NOSYSTEM",
        "airness.spring.context.evidence.file", "configurationParameters", "excludeJUnit5Engines",
        "excludedGroups", "excludes", "excludesFile", "failIfNoSpecifiedTests", "failIfNoTests",
        "failOnFlakeCount", "groups", "includeJUnit5Engines", "includes", "includesFile",
        "rerunFailingTestsCount", "skip", "skipAfterFailureCount", "skipExec", "skipITs", "skipTests",
        "suiteXmlFiles", "summaryFile", "summaryFiles", "test", "testFailureIgnore"
    );
    private static final Map<String, Set<String>> PROTECTED_PLUGIN_CONFIGURATION = Map.of(
        "maven-compiler-plugin",
        Set.of(
            "annotationProcessorPaths", "compilerArgs", "compilerId", "executable", "failOnError", "failOnWarning",
            "fork", "outputDirectory", "parameters", "proc", "release", "showWarnings", "skipMain", "source",
            "target", "testRelease", "testSource", "testTarget"
        ),
        "maven-surefire-plugin",
        TEST_CONFIGURATION,
        "maven-failsafe-plugin",
        TEST_CONFIGURATION,
        "maven-enforcer-plugin",
        Set.of("fail", "failFast", "rules", "rulesToExecute", "rulesToSkip", "skip"),
        /*
         * The plugin is the project's to bind for copying or unpacking, but its plugin-level configuration and
         * a default-* execution both reach the dependency analysis the parent binds, so each name that selects
         * what that analysis reads or concludes is the harness's. A dependency the analysis must not report is
         * one the harness's own lists name, never one a child adds beside them.
         */
        "maven-dependency-plugin",
        Set.of(
            "analyzer", "excludedClasses", "failOnWarning", "ignoreAllNonTestScoped", "ignoreNonCompile",
            "ignoreUnusedRuntime", "ignoredDependencies", "ignoredNonTestScopedDependencies", "ignoredPackagings",
            "ignoredUnusedDeclaredDependencies", "ignoredUsedUndeclaredDependencies", "skip", "usedDependencies"
        )
    );
    private static final Set<String> BANNED_GROUPS = Set.of("org.pitest");
    // Maven names every execution it binds from a lifecycle mapping "default-" followed by the goal, so
    // an execution written under one of those names edits the inherited run rather than adding to it.
    private static final String LIFECYCLE_EXECUTION = "default-";
    // The profile ids the Airness parents declare, besides every airness-* id. Maven activates a selected id in
    // every model of the lineage, and a profile active by default in a project's own model is active for that
    // project, so a project profile of one of these ids joins the harness's own or stands in for it unasked.
    private static final Set<String> HARNESS_PROFILES = Set.of("delta", "extended", "format", "release");
    private static final String HARNESS_PREFIX = "airness-";

    /**
     * Every child declaration that can weaken or make dependency resolution machine-specific.
     *
     * @param pom raw child pom
     * @return problems ordered by their message
     */
    public static List<String> problems(Path pom) {
        Element root = Xml.parse(Repository.read(pom)).getDocumentElement();
        return Stream.of(
            ProjectProperties.problems(root),
            VersionProperties.problems(root),
            PomPropertyOrder.problems(root).stream(),
            executionProblems(root),
            executionReferenceProblems(root),
            profileProblems(root),
            testPhaseProblems(root),
            pluginConfigurationProblems(root),
            mergeOverrideProblems(root),
            systemDependencyProblems(root),
            bannedGroupProblems(root),
            ReactiveDeclarations.problems(root)
        ).flatMap(stream -> stream).sorted().toList();
    }

    private static Stream<String> bannedGroupProblems(Element root) {
        return Stream.of(
            DeclaredCoordinates.plugins(root),
            DeclaredCoordinates.dependencies(root),
            DeclaredCoordinates.paths(root)
        ).flatMap(stream -> stream)
            .filter(MavenModelPolicy::bannedGroup)
            .map(MavenModelPolicy::coordinate)
            .distinct()
            .map(coordinate -> "Remove " + coordinate + "; Airness runs no mutation analysis");
    }

    private static boolean bannedGroup(Node declaration) {
        return BANNED_GROUPS.contains(Xml.text(declaration, "groupId").orElse(""));
    }

    private static Stream<String> executionProblems(Element root) {
        return DeclaredCoordinates.plugins(root)
            .flatMap(MavenModelPolicy::executions)
            .map(Xml::idTextOrEmpty)
            .filter(id -> id.startsWith(HARNESS_PREFIX))
            .filter(id -> !(DocumentLint.EXECUTION.equals(id) && DocumentLint.exempt(root)))
            .distinct()
            .map(id -> "Remove child execution " + id + "; Airness owns every airness-* execution");
    }

    /*
     * Maven fills the properties of an id in before it merges executions, so an id that reads one can become the id
     * of an inherited execution, which the rule above reads only as it is written.
     */
    private static Stream<String> executionReferenceProblems(Element root) {
        return DeclaredCoordinates.plugins(root)
            .flatMap(MavenModelPolicy::executions)
            .map(Xml::idTextOrEmpty)
            .filter(id -> id.contains("${"))
            .distinct()
            .map(id -> "Write the id of child execution " + id + " without a property; it can name an inherited one");
    }

    private static Stream<String> profileProblems(Element root) {
        return Xml.firstChild(root, "profiles").stream()
            .flatMap(profiles -> Xml.children(profiles, "profile").stream())
            .map(Xml::idTextOrEmpty)
            .filter(id -> HARNESS_PROFILES.contains(id) || id.startsWith(HARNESS_PREFIX))
            .distinct()
            .map(id -> "Remove child profile " + id + "; Airness owns every profile of that id, so name yours apart");
    }

    private static Stream<String> pluginConfigurationProblems(Element root) {
        return DeclaredCoordinates.plugins(root)
            .filter(MavenModelPolicy::mavenPlugin)
            .flatMap(MavenModelPolicy::protectedConfigurationProblems)
            .distinct();
    }

    private static Stream<String> testPhaseProblems(Element root) {
        return DeclaredCoordinates.plugins(root)
            .filter(MavenModelPolicy::mavenPlugin)
            .filter(plugin -> "maven-surefire-plugin".equals(Xml.text(plugin, "artifactId").orElse("")))
            .flatMap(MavenModelPolicy::executions)
            .filter(execution -> "default-test".equals(Xml.idTextOrEmpty(execution)))
            .flatMap(execution -> Xml.text(execution, "phase").stream())
            .filter(phase -> !"test".equals(phase))
            .map(
                phase -> "Remove child execution default-test phase " + phase
                    + "; it moves an inherited test execution"
            );
    }

    private static Stream<String> mergeOverrideProblems(Element root) {
        return DeclaredCoordinates.plugins(root)
            .filter(MavenModelPolicy::mavenPlugin)
            .flatMap(MavenModelPolicy::mergeControls)
            .filter(element -> "override".equals(element.getAttribute("combine.self")))
            .map(
                element -> "Remove child " + element.getTagName()
                    + " combine.self=override; it discards inherited Airness configuration"
            ).distinct();
    }

    private static Stream<String> protectedConfigurationProblems(Node plugin) {
        String artifact = Xml.text(plugin, "artifactId").orElse("");
        Set<String> protectedNames = PROTECTED_PLUGIN_CONFIGURATION.getOrDefault(artifact, Set.of());
        return inheritedConfigurations(plugin)
            .flatMap(configuration -> descendants(configuration).map(Element::getTagName))
            .filter(protectedNames::contains)
            .map(
                name -> "Remove child " + artifact + " configuration " + name
                    + "; it changes an Airness-owned check input"
            );
    }

    /**
     * The configurations that reach a binding the project inherited rather than one it added.
     *
     * <p>The plugin-level configuration is one of them. So is the configuration of an execution named
     * after a default lifecycle id, because Maven merges executions by id and such an execution edits
     * the binding the lifecycle already made. Reading only the plugin level left
     * {@code default-test} free to carry {@code skip} and turn the suite off unreported.
     *
     * <p>An execution the project adds under a name of its own is left alone, since it binds work
     * beside the inherited run rather than replacing it. An {@code airness-*} name is refused whole by
     * {@link #executionProblems} before this is reached.
     *
     * @param plugin the declared plugin element
     * @return every configuration element that can change an inherited binding
     */
    private static Stream<Element> inheritedConfigurations(Node plugin) {
        Stream<Element> pluginConfiguration = Xml.firstChild(plugin, "configuration").stream();
        Stream<Element> lifecycleConfiguration = executions(plugin)
            .filter(execution -> Xml.text(execution, "id").orElse("").startsWith(LIFECYCLE_EXECUTION))
            .flatMap(execution -> Xml.firstChild(execution, "configuration").stream());
        return Stream.concat(pluginConfiguration, lifecycleConfiguration);
    }

    private static Stream<String> systemDependencyProblems(Element root) {
        return DeclaredCoordinates.dependencies(root)
            .filter(MavenModelPolicy::systemDependency)
            .map(MavenModelPolicy::coordinate)
            .distinct()
            .map(coordinate -> "Remove system-scoped dependency " + coordinate + "; use a repository coordinate");
    }

    private static boolean systemDependency(Node dependency) {
        return "system".equals(Xml.text(dependency, "scope").orElse(""))
            || Xml.firstChild(dependency, "systemPath").isPresent();
    }

    private static boolean mavenPlugin(Node plugin) {
        String group = Xml.text(plugin, "groupId").orElse(DeclaredCoordinates.MAVEN_PLUGIN_GROUP);
        return DeclaredCoordinates.MAVEN_PLUGIN_GROUP.equals(group)
            && PROTECTED_PLUGIN_CONFIGURATION.containsKey(Xml.text(plugin, "artifactId").orElse(""));
    }

    private static Stream<Node> executions(Node plugin) {
        return Xml.firstChild(plugin, "executions").stream()
            .flatMap(executions -> Xml.children(executions, "execution").stream())
            .map(Node.class::cast);
    }

    private static Stream<Element> configurations(Node plugin) {
        Stream<Element> pluginConfiguration = Xml.firstChild(plugin, "configuration").stream();
        Stream<Element> executionConfiguration = executions(plugin)
            .flatMap(execution -> Xml.firstChild(execution, "configuration").stream());
        return Stream.concat(pluginConfiguration, executionConfiguration);
    }

    private static Stream<Element> mergeControls(Node plugin) {
        Stream<Element> declaration = Stream.of((Element) plugin);
        Stream<Element> executions = Xml.firstChild(plugin, "executions").stream();
        Stream<Element> configured = configurations(plugin)
            .flatMap(configuration -> Stream.concat(Stream.of(configuration), descendants(configuration)));
        return Stream.of(declaration, executions, configured).flatMap(stream -> stream);
    }

    private static Stream<Element> descendants(Element root) {
        return IntStream.range(0, root.getElementsByTagName("*").getLength())
            .mapToObj(index -> root.getElementsByTagName("*").item(index))
            .map(Element.class::cast);
    }

    private static String coordinate(Node dependency) {
        return Xml.text(dependency, "groupId").orElse("") + ':'
            + Xml.text(dependency, "artifactId").orElse("");
    }
}
