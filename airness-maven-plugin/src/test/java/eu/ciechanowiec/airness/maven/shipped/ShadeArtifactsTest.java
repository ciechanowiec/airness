package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.model.Build;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The dependencies a module's shade plugin copies, read from the artifact set of each of its configurations.
 */
class ShadeArtifactsTest {

    private static final String JAR = "jar";
    private static final String LANGUAGETOOL = "org.languagetool";
    private static final String INCLUDE = "IncludeResourceTransformer";
    private static final Artifact NETTY = artifact("io.grpc", "grpc-netty-shaded", JAR, "");
    private static final Artifact CORE = artifact("io.grpc", "grpc-core", JAR, "");
    private static final Artifact NATIVE = artifact("com.example", "codec", JAR, "linux-x86_64");
    private static final Artifact BUNDLE = artifact("com.example", "codec", "zip", "");
    private static final Artifact LANGUAGETOOL_CORE = artifact(LANGUAGETOOL, "languagetool-core", JAR, "");
    private static final Artifact ENGLISH = artifact(LANGUAGETOOL, "language-en", JAR, "");
    private static final Artifact POLISH = artifact(LANGUAGETOOL, "language-pl", JAR, "models");
    private static final Artifact REGEX = artifact("edu.washington.cs.knowitall", "openregex", JAR, "");

    static {
        LANGUAGETOOL_CORE.setFile(new File("repository", "languagetool-core-1.0.jar"));
        POLISH.setFile(new File("repository", "language-pl-1.0-models.jar"));
    }

    @Test
    void keepsEveryDependencyOfAModuleThatDoesNotShade() {
        assertEquals(List.of(NETTY, CORE), copied(module()));
    }

    @Test
    void leavesOutWhatAnExecutionExcludes() {
        MavenProject module = module(execution(set(List.of(), List.of("*:grpc-netty-shaded"))));
        assertEquals(List.of(CORE), copied(module));
    }

    @Test
    void keepsOnlyWhatTheIncludesNameWhenThereAreAny() {
        MavenProject module = module(execution(set(List.of("io.grpc:grpc-core"), List.of())));
        assertEquals(List.of(CORE), copied(module));
    }

    @Test
    void anExcludeOutweighsAnIncludeOfTheSameDependency() {
        MavenProject module = module(execution(set(List.of("io.grpc:*"), List.of("io.grpc:grpc-core"))));
        assertEquals(List.of(NETTY), copied(module));
    }

    @Test
    void keepsWhatAnyExecutionCopiesAndEverythingForAnExecutionWithoutConfiguration() {
        MavenProject excluding = module(
            execution(set(List.of(), List.of("io.grpc:grpc-core"))),
            execution(set(List.of(), List.of("io.grpc:grpc-netty-shaded")))
        );
        assertEquals(List.of(NETTY, CORE), copied(excluding));
        MavenProject unconfigured = module(execution(set(List.of(), List.of("io.grpc:*"))), execution(null));
        assertEquals(List.of(NETTY, CORE), copied(unconfigured));
    }

    @Test
    void readsThePluginConfigurationWhenTheModuleDeclaresNoExecution() {
        Plugin shade = shade();
        shade.setConfiguration(set(List.of(), List.of("io.grpc:grpc-core")));
        assertEquals(List.of(NETTY), copied(project(shade)));
    }

    @Test
    void shipsWhatTheArtifactSetCopiesAndNothingItLeavesOut() {
        MavenProject module = module(execution(set(List.of(), List.of("io.grpc:grpc-netty-shaded"))));
        assertEquals(List.of(CORE), ShadeArtifacts.shipped(module, List.of(NETTY, CORE)).toList());
        assertEquals(List.of(NETTY, CORE), ShadeArtifacts.shipped(module(), List.of(NETTY, CORE)).toList());
    }

    /*
     * A library under the LGPL is left out of the artifact set and carried whole: the build copies its archive,
     * with or without its version, and the shade includes that file under a path of its own.
     */
    @Test
    void shipsALeftOutDependencyAShadeConfigurationCarriesWhole() {
        assertEquals(
            List.of(CORE, LANGUAGETOOL_CORE, ENGLISH, POLISH),
            ShadeArtifacts.shipped(carrying(), List.of(CORE, LANGUAGETOOL_CORE, ENGLISH, POLISH, REGEX)).toList(),
            "only an included file ships a left-out dependency, and only one an include transformer names"
        );
    }

    // Leaves out the LanguageTool libraries and openregex, and includes three of them whole, each named differently.
    private static MavenProject carrying() {
        Xpp3Dom transformers = new Xpp3Dom("transformers");
        transformers.addChild(transformer(INCLUDE, "/build/target/lib/languagetool-core.jar"));
        transformers.addChild(transformer(INCLUDE, "lib/language-en-1.0.jar"));
        transformers.addChild(transformer(INCLUDE, "C:\\build\\lib\\language-pl-1.0-models.jar"));
        transformers.addChild(transformer("ManifestResourceTransformer", "openregex.jar"));
        Xpp3Dom configuration = set(List.of(), List.of("org.languagetool:*", "edu.washington.cs.knowitall:openregex"));
        configuration.addChild(transformers);
        return module(execution(configuration));
    }

    @Test
    void readsAPatternPartByPartWithWildcards() {
        assertTrue(ShadeArtifacts.names("io.grpc", NETTY), "a group alone names every artifact of it");
        assertTrue(ShadeArtifacts.names("io.*:grpc-?etty-shaded", NETTY));
        assertFalse(ShadeArtifacts.names("io.grpc:grpc-netty", NETTY), "a pattern names the whole identifier");
        assertTrue(ShadeArtifacts.names("com.example:codec:linux-*", NATIVE), "a third part is the classifier");
        assertFalse(ShadeArtifacts.names("com.example:codec:linux-*", BUNDLE));
        assertTrue(ShadeArtifacts.names("com.example:codec:zip:", BUNDLE), "four parts are type and classifier");
        assertFalse(ShadeArtifacts.names("com.example:codec:zip:", NATIVE));
        assertTrue(ShadeArtifacts.names("com.example:codec:*:*", NATIVE));
    }

    // Every case hands the module the same two dependencies, one each of a pair a shade commonly splits.
    private static List<Artifact> copied(MavenProject module) {
        return ShadeArtifacts.copied(module, Stream.of(NETTY, CORE)).toList();
    }

    private static MavenProject module(PluginExecution... executions) {
        if (executions.length == 0) {
            return project();
        }
        Plugin shade = shade();
        Stream.of(executions).forEach(shade::addExecution);
        return project(shade);
    }

    private static MavenProject project(Plugin... plugins) {
        Build build = new Build();
        Stream.of(plugins).forEach(build::addPlugin);
        Model model = new Model();
        model.setBuild(build);
        return new MavenProject(model);
    }

    private static Plugin shade() {
        Plugin shade = new Plugin();
        shade.setGroupId("org.apache.maven.plugins");
        shade.setArtifactId("maven-shade-plugin");
        return shade;
    }

    private static PluginExecution execution(@Nullable Xpp3Dom configuration) {
        PluginExecution execution = new PluginExecution();
        execution.setConfiguration(configuration);
        return execution;
    }

    private static Xpp3Dom set(List<String> includes, List<String> excludes) {
        Xpp3Dom set = new Xpp3Dom("artifactSet");
        set.addChild(list("includes", "include", includes));
        set.addChild(list("excludes", "exclude", excludes));
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        configuration.addChild(set);
        return configuration;
    }

    private static Xpp3Dom list(String name, String entry, List<String> values) {
        Xpp3Dom list = new Xpp3Dom(name);
        values.forEach(
            value -> {
                Xpp3Dom child = new Xpp3Dom(entry);
                child.setValue(value);
                list.addChild(child);
            }
        );
        return list;
    }

    // A transformer of the given kind, which names a file as an include transformer does.
    private static Xpp3Dom transformer(String implementation, String file) {
        Xpp3Dom transformer = new Xpp3Dom("transformer");
        transformer.setAttribute("implementation", "org.apache.maven.plugins.shade.resource." + implementation);
        Xpp3Dom named = new Xpp3Dom("file");
        named.setValue(file);
        transformer.addChild(named);
        return transformer;
    }

    private static Artifact artifact(String group, String name, String type, String classifier) {
        return new DefaultArtifact(group, name, "1.0", "runtime", type, classifier, new DefaultArtifactHandler(type));
    }
}
