package eu.ciechanowiec.airness.maven.opentofu;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One {@code run} block of a test file.
 *
 * @param tested the directory of the module the test file belongs to
 * @param file   the test file
 * @param source the whole test file
 * @param block  the run
 */
record TestRun(Path tested, Path file, Block source, Block block) {

    private static final String RUN = "run";
    private static final String OVERRIDE = "override_module";
    private static final String VARIABLES = "variables";
    private static final String EXPECTED = "expect_failures";

    static Stream<TestRun> of(Path tested, Path file) {
        Block whole = Block.read(file);
        return whole.all(RUN).map(run -> new TestRun(tested, file, whole, run));
    }

    String name() {
        return String.join(".", this.block.labels());
    }

    /**
     * The module the run plans or applies.
     *
     * @return the directory of the module the run names, or of the module its file belongs to
     */
    Path module() {
        return this.block.all(Block.MODULE).map(called -> called.literal("source")).findFirst()
            .map(named -> this.tested.resolve(named).normalize()).orElse(this.tested);
    }

    List<String> expected() {
        return this.block.references(EXPECTED);
    }

    boolean proves() {
        return this.block.holds("assert") || !this.expected().isEmpty();
    }

    /**
     * Whether the run plans everything its module declares, with the values the module's own files give its variables.
     *
     * @param committed the variables those files set
     * @return whether nothing is left out or replaced
     */
    boolean whole(Set<String> committed) {
        boolean own = !this.block.holds(Block.MODULE) && this.expected().isEmpty();
        boolean unchanged = this.variables().noneMatch(committed::contains)
            && Stream.of(this.source, this.block).noneMatch(part -> part.holds(OVERRIDE));
        return own && unchanged && this.unnarrowed();
    }

    /**
     * Whether another run of the file reads what this one made, so it sets that run up.
     *
     * @return whether an expression of the file names the run
     */
    boolean prepares() {
        Pattern reference = Pattern.compile("(?<![\\w.-])run\\." + Pattern.quote(this.name()) + "(?![\\w-])");
        return this.source.expressions().anyMatch(expression -> reference.matcher(expression).find());
    }

    private boolean unnarrowed() {
        Set<String> options = this.block.all("plan_options")
            .flatMap(plan -> Stream.concat(plan.names(), Stream.of(plan.literal("mode"))))
            .collect(Collectors.toUnmodifiableSet());
        return Stream.of("target", "refresh-only").noneMatch(options::contains);
    }

    private Stream<String> variables() {
        return Stream.of(this.source, this.block).flatMap(part -> part.all(VARIABLES)).flatMap(Block::names);
    }
}
