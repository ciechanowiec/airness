package eu.ciechanowiec.airness.governance.bytecode;

import eu.ciechanowiec.airness.governance.Findings;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Fails on the structural problems only the whole build shows, because each needs every caller or every subclass in
 * view: a class only one other package uses, a result no caller reads, a method only a nested class calls, a
 * parameter every caller passes the same constant, a package of exceptions alone, an abstract class nothing extends,
 * and a deprecated class, method or field the build still uses.
 *
 * <p>It reads the compiled classes of every module of the build at once, so a caller in another module counts like
 * one beside the code it calls. A test class counts as a caller, a user and a subclass, since it uses the code
 * through the contract the code states, but a deprecated use from a test does not, since a test pins deprecated
 * behavior until it goes. The rules about methods judge the methods of test classes too, since a test helper
 * shapes the tests that read it. The rules about classes and packages judge production classes alone, since where
 * a test class sits follows the class it tests.
 *
 * <p>Each rule has an identifier that {@link SuppressWarnings} names, on the declaration a finding is about or a
 * class around it, to set that one finding aside. A suppression of one of these rules that sets nothing aside is a
 * finding too.
 */
public final class ProjectStructureCheck {

    private static final String UNUSED = "Suppressions of the project structure rules that set no finding aside";

    private final List<CompiledModule> modules;

    /**
     * Names the modules to read.
     *
     * @param modules every module of the build, the ones the check judges and the ones it reads as context
     */
    public ProjectStructureCheck(Collection<CompiledModule> modules) {
        this.modules = List.copyOf(modules);
    }

    /**
     * The verdict of each rule over the judged modules.
     *
     * @return one verdict per rule, then the one over unused suppressions
     */
    public List<Findings> findings() {
        ProjectClasses project = ProjectClasses.read(this.modules);
        StructureSuppressions suppressions = new StructureSuppressions(project);
        Map<StructureRule, List<String>> reported = Stream.of(
            new TypeRules(project).findings(), new MethodRules(project).findings(),
            new DeprecationRule(project).findings()
        ).flatMap(stream -> stream).filter(finding -> !suppressions.suppresses(finding)).collect(
            Collectors.groupingBy(
                StructureFinding::rule, Collectors.mapping(StructureFinding::message, Collectors.toList())
            )
        );
        Stream<Findings> rules = Stream.of(StructureRule.values()).map(
            rule -> new Findings(rule.headline(), reported.getOrDefault(rule, List.of()).stream().sorted().toList())
        );
        return Stream.concat(rules, Stream.of(new Findings(UNUSED, suppressions.unused(this.modules)))).toList();
    }
}
