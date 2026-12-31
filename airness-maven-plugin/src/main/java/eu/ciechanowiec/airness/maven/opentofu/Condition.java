package eu.ciechanowiec.airness.maven.opentofu;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A condition a module holds itself to: the {@code validation} of a variable, a {@code check}, or a
 * {@code precondition} or {@code postcondition} of a resource of any kind, a data source or an output.
 *
 * @param module  the directory of the module
 * @param address how a test names what carries the condition, such as {@code var.size}
 * @param kind    the block that states the condition
 * @param file    the file that holds it
 * @param line    the line it starts on, or 0 where the file gives none
 */
record Condition(Path module, String address, String kind, Path file, int line) {

    private static final Set<String> LIFECYCLE = Set.of("precondition", "postcondition");
    private static final String VALIDATION = "validation";
    private static final String CHECK = "check";

    /**
     * The conditions of one configuration file.
     *
     * @param module the directory of the module
     * @param file   the file
     * @return the conditions, in the order written
     */
    static Stream<Condition> of(Path module, Path file) {
        return Block.read(file).blocks().stream().flatMap(
            block -> address(block).stream().flatMap(
                address -> conditions(block)
                    .map(found -> new Condition(module, address, found.type(), file, found.line()))
            )
        );
    }

    /**
     * What a finding calls the condition.
     *
     * @return the block that states it and what carries it
     */
    String named() {
        return this.kind + " of " + this.address;
    }

    /**
     * Whether a test makes the condition fail.
     *
     * @param runs every run of the repository's tests
     * @return whether one of them runs the module and expects the failure
     */
    boolean proven(Collection<TestRun> runs) {
        return runs.stream().filter(run -> run.module().equals(this.module))
            .anyMatch(run -> run.expected().contains(this.address));
    }

    private static Optional<String> address(Block block) {
        String labels = String.join(".", block.labels());
        return switch (block.type()) {
            case "variable" -> Optional.of("var." + labels);
            case "resource" -> Optional.of(labels);
            case "data", "ephemeral", "output", CHECK -> Optional.of(block.type() + '.' + labels);
            default -> Optional.empty();
        };
    }

    private static Stream<Block> conditions(Block block) {
        return switch (block.type()) {
            case "variable" -> block.all(VALIDATION);
            case "output" -> stated(block);
            case CHECK -> Stream.of(block);
            default -> block.all("lifecycle").flatMap(Condition::stated);
        };
    }

    private static Stream<Block> stated(Block block) {
        return block.blocks().stream().filter(inner -> LIFECYCLE.contains(inner.type()));
    }
}
