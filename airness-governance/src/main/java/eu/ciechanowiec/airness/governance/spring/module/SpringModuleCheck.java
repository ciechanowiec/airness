package eu.ciechanowiec.airness.governance.spring.module;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import eu.ciechanowiec.airness.governance.java.JavaSources;
import eu.ciechanowiec.airness.governance.java.PackageCycleCheck;
import eu.ciechanowiec.airness.governance.spring.SpringReactorCheck;
import eu.ciechanowiec.airness.governance.spring.SpringTypes;
import eu.ciechanowiec.airness.governance.template.TemplateIndex;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads every Java source of one module before judging any of them.
 *
 * <p>This is the check for the rules whose two halves live in different files, and it is therefore the one check here
 * that cannot answer from the source in front of it.
 * {@link eu.ciechanowiec.airness.governance.spring.source.SpringSourceCheck} reads a file and reports on that file.
 * This reads the module and reports on a file because of what a different one said. The shape is the one
 * {@link PackageCycleCheck} already uses.
 *
 * <p>The module rather than the reactor is the scope, because a controller and the entity it returns are
 * compiled together or they do not compile at all. A question that genuinely spans modules is asked by
 * {@link SpringReactorCheck} instead, which runs once for the whole build.
 *
 * <p>Some rules here reach past Java into the resource trees, because the profile a test activates is answered by a
 * file rather than by a type. {@link eu.ciechanowiec.airness.governance.spring.configuration.SpringConfigurationCheck}
 * reads what those files say and this reads only which of them exist, so the two do not overlap: a profile file is a
 * fact about the module that a rule over Java needs, in the same way the entity list is.
 *
 * <p>The markup is read in both directions. {@link SpringViewRules} asks whether a name written in Java
 * is answered by a document, and {@link SpringFragmentRules} asks whether a fragment written in a
 * document is named by anything, so the two halves of one question are answered from one reading of
 * each tree.
 */
public final class SpringModuleCheck {

    private static final String EXPOSED_ENTITIES
        = "Persistence entities carried by a web request or response";
    private static final String UNHANDLED_ERRORS
        = "Controllers left to the framework's own error page";
    private static final String CONTROLLERS_ON_REPOSITORIES
        = "Controllers holding the repository layer directly";
    private static final String INSTANTIATED_COMPONENTS
        = "Components built with new rather than taken from the container";
    private static final String UNPROVIDED_PROTOTYPES
        = "Prototype beans injected into a singleton that is built once";
    private static final String MISSING_PROFILES
        = "Test profiles activated with nothing to activate";
    private static final String UNREGISTERED_PROPERTIES
        = "Configuration property types nothing in the module registers";
    private static final String UNACTIVATED_PROFILES
        = "Test profile files that nothing activates";
    private static final String UNRESOLVED_VIEWS
        = "View names that reach no template the module ships";
    private static final String MISCOUNTED_VIEW_ARGUMENTS
        = "Fragment views handed an argument list the declaration does not take";
    private static final String UNREACHED_FRAGMENTS
        = "Fragments the module declares that nothing in it reaches";
    private static final String IMPLICIT_BEAN_CHOICES
        = "Injection points relying on an implicit choice among local beans";
    private static final String IMPLICIT_HIERARCHIES
        = "Persistence inheritance mappings relying on provider naming defaults";
    private static final String COMPONENT_REGISTRARS
        = "Bean registrars declared as component-scanned beans";
    private static final String UNIMPORTED_REGISTRARS
        = "Bean registrars that no configuration imports";
    private static final String REDUNDANT_REPOSITORIES
        = "Spring Data repository interfaces carrying a redundant stereotype";
    private static final Pattern PROFILE_FILE
        = Pattern.compile("application-(.+)\\.(?:yml|yaml|properties)");
    private static final String TESTS = "test";

    private final SpringTypes types;
    private final TemplateIndex markup;
    private final int sources;
    private final Set<String> profiles;
    private final Map<String, String> tested;

    /**
     * Reads the sources and records the types they declare.
     *
     * @param root          repository root the offences are reported relative to
     * @param sourceRoots   source directories of the module
     * @param resourceRoots resource directories of the module, main and test alike
     */
    public SpringModuleCheck(Path root, Collection<Path> sourceRoots, Collection<Path> resourceRoots) {
        List<Path> found = JavaSources.under(root, sourceRoots);
        this.sources = found.size();
        this.types = SpringTypes.over(root, found);
        this.markup = new TemplateIndex(root, resourceRoots);
        List<Path> files = profileFiles(root, resourceRoots);
        this.profiles = named(files);
        this.tested = tested(root, files);
    }

    /**
     * How many sources the check read, which the goal refuses a zero of.
     *
     * @return the number of Java sources in scope
     */
    public int scanned() {
        return this.sources;
    }

    /**
     * How many types those sources declared, which a report names so that a source declaring none reads
     * as the empty scope it is rather than as a module that broke nothing.
     *
     * @return the number of declared types
     */
    public int types() {
        return this.types.size();
    }

    /**
     * The views a controller of the module returns that no static rule reads, which are reported rather
     * than judged because a view chosen at runtime is ordinary.
     *
     * @return one line per such view, by source and line
     */
    public List<String> unassessedViews() {
        return SpringViewRules.unassessedViews(this.types);
    }

    /**
     * Every module-wide rule and the sources that break it.
     *
     * @return one verdict per rule
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(EXPOSED_ENTITIES, SpringModuleRules.exposedEntities(this.types)),
            new Findings(UNHANDLED_ERRORS, SpringModuleRules.unhandledErrors(this.types)),
            new Findings(CONTROLLERS_ON_REPOSITORIES, SpringModuleRules.controllersOnRepositories(this.types)),
            new Findings(INSTANTIATED_COMPONENTS, SpringWiringRules.instantiatedComponents(this.types)),
            new Findings(UNPROVIDED_PROTOTYPES, SpringWiringRules.prototypesWithoutProviders(this.types)),
            new Findings(MISSING_PROFILES, SpringTestRules.missingProfiles(this.types, this.profiles)),
            new Findings(UNREGISTERED_PROPERTIES, SpringWiringRules.unregisteredProperties(this.types)),
            new Findings(UNACTIVATED_PROFILES, SpringTestRules.unactivatedProfiles(this.types, this.tested)),
            new Findings(UNRESOLVED_VIEWS, SpringViewRules.unresolvedViews(this.types, this.markup)),
            new Findings(
                MISCOUNTED_VIEW_ARGUMENTS,
                SpringViewRules.miscountedViewArguments(this.types, this.markup)
            ),
            new Findings(
                UNREACHED_FRAGMENTS,
                SpringFragmentRules.unreachedFragments(this.types, this.markup)
            ),
            new Findings(IMPLICIT_BEAN_CHOICES, SpringBeanChoiceRules.implicitChoices(this.types)),
            new Findings(
                IMPLICIT_HIERARCHIES,
                SpringPersistenceHierarchyRules.implicitMappings(this.types)
            ),
            new Findings(COMPONENT_REGISTRARS, SpringRegistrarRules.componentRegistrars(this.types)),
            new Findings(UNIMPORTED_REGISTRARS, SpringRegistrarRules.unimportedRegistrars(this.types)),
            new Findings(REDUNDANT_REPOSITORIES, SpringDataRules.redundantStereotypes(this.types))
        );
    }

    /*
     * The configuration files this module carries that are named after a profile. Only the name is taken
     * from them, since whether the file says anything useful is a question the configuration check
     * already asks of it.
     */
    private static List<Path> profileFiles(Path root, Collection<Path> resourceRoots) {
        List<Path> resolved = resourceRoots.stream().map(root::resolve).map(Path::normalize).toList();
        return Repository.trackedFiles(root).stream()
            .filter(file -> resolved.stream().anyMatch(file::startsWith))
            .filter(file -> PROFILE_FILE.matcher(file.getFileName().toString()).matches())
            .toList();
    }

    private static Set<String> named(Collection<Path> files) {
        return files.stream()
            .map(SpringModuleCheck::profileOf)
            .collect(Collectors.toCollection(TreeSet::new));
    }

    /*
     * Only the test trees, because only there is the absence of an activation conclusive. A file under
     * the main resources may be selected by a deployment this repository does not hold.
     */
    private static Map<String, String> tested(Path root, Collection<Path> files) {
        return files.stream()
            .filter(SpringModuleCheck::underTests)
            .collect(
                Collectors.toMap(
                    SpringModuleCheck::profileOf, file -> root.relativize(file).toString(),
                    (first, _) -> first, TreeMap::new
                )
            );
    }

    private static String profileOf(Path file) {
        Matcher named = PROFILE_FILE.matcher(file.getFileName().toString());
        if (!named.matches()) {
            throw new IllegalArgumentException("Not a Spring profile file: " + file);
        }
        return Objects.requireNonNull(named.group(1));
    }

    private static boolean underTests(Path file) {
        for (Path segment : file) {
            if (TESTS.equals(segment.toString())) {
                return true;
            }
        }
        return false;
    }
}
