package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.Attributes;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CompoundElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.MethodParameterInfo;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.classfile.instruction.IncrementInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.StoreInstruction;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The rules that judge a method by all of its callers: a result no caller reads, a method only a nested class
 * calls, and a parameter every caller passes the same constant.
 *
 * <p>A test is a caller like any other, since it calls the method through the contract the method states: a result
 * a test asserts on is read, and a parameter a test varies varies. The methods of test classes are judged too, since
 * a test helper whose every caller passes it the same value says less than the constant it is always given. A
 * method a method reference names is passed over by the first and the last rule, because the code that holds the
 * reference decides what it passes and whether it reads the result.
 *
 * <p>The last rule judges a method only when every call is in its own class or a class nested in it, where the
 * constant the calls pass is the class's own to move into the method. A class file keeps a constant a caller names
 * as the bare value, so the independent limits of two other classes that happen to be equal would read as one value,
 * and moving it would merge two decisions. It passes over a public method, which callers outside the build may call
 * too, and a parameter the method assigns, which then stands for more than what the callers pass.
 */
final class MethodRules {

    private final ProjectClasses project;
    private final Overrides overrides;
    private final Map<MemberKey, List<MethodUse>> uses;

    /**
     * Groups every use of the build by the method it reaches.
     *
     * @param project the classes of the build
     */
    MethodRules(ProjectClasses project) {
        this.project = project;
        this.overrides = new Overrides(project);
        this.uses = project.methodUses().stream().flatMap(
            use -> project.declaration(use.target()).map(declaration -> Map.entry(declaration, use)).stream()
        ).collect(
            Collectors.groupingBy(Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList()))
        );
    }

    /**
     * Every finding of the three rules over the production and test classes of the judged modules.
     *
     * @return the findings
     */
    Stream<StructureFinding> findings() {
        return this.project.judgedWithTests().flatMap(
            type -> type.methods().stream().flatMap(
                method -> Stream.of(
                    this.returnValue(type, method), this.nestedCaller(type, method), this.parameters(type, method)
                ).flatMap(finding -> finding)
            )
        );
    }

    private List<MethodUse> uses(MemberKey method) {
        return this.uses.getOrDefault(method, List.of());
    }

    private Stream<StructureFinding> returnValue(CompiledClass type, MethodModel method) {
        MemberKey key = type.key(method);
        List<MethodUse> calls = this.uses(key);
        boolean dropped = !calls.isEmpty() && calls.stream().noneMatch(MethodUse::handle)
            && calls.stream().allMatch(MethodUse::discarded);
        boolean judged = key.returnsValue() && this.overrides.alone(type, method) && !returnsItself(method);
        return dropped && judged
            ? Stream.of(
                StructureFinding.of(
                    StructureRule.RETURN_VALUE, key,
                    key.readable() + " returns a value none of its " + calls.size() + " call(s) reads"
                )
            )
            : Stream.empty();
    }

    private Stream<StructureFinding> nestedCaller(CompiledClass type, MethodModel method) {
        MemberKey key = type.key(method);
        Set<String> callers = this.uses(key).stream().filter(use -> !use.from().equals(key)).map(MethodUse::caller)
            .collect(Collectors.toUnmodifiableSet());
        boolean hidden = !method.flags().has(AccessFlag.PUBLIC) && !method.flags().has(AccessFlag.PROTECTED);
        return callers.size() == 1 && hidden && this.overrides.alone(type, method)
            ? callers.stream().filter(caller -> this.nestedIn(caller, type.name())).map(
                caller -> StructureFinding.of(
                    StructureRule.NESTED_CALLER, key,
                    key.readable() + " is called only from " + caller.replace('/', '.').replace('$', '.')
                        + ", nested in its class, so it belongs there"
                )
            )
            : Stream.empty();
    }

    private Stream<StructureFinding> parameters(CompiledClass type, MethodModel method) {
        MemberKey key = type.key(method);
        List<MethodUse> calls = this.uses(key);
        boolean judged = this.local(type, calls) && !method.flags().has(AccessFlag.PUBLIC)
            && this.overrides.alone(type, method);
        if (calls.isEmpty() || !judged) {
            return Stream.empty();
        }
        return IntStream.range(0, key.parameters()).filter(parameter -> kept(method, parameter)).boxed().flatMap(
            parameter -> single(calls, parameter).map(
                value -> StructureFinding.of(
                    StructureRule.PARAMETER_VALUE, key,
                    "the parameter " + name(method, parameter) + " of " + key.readable() + " receives " + value
                        + " from each of its " + calls.size() + " call(s)"
                )
            ).stream()
        );
    }

    // The one constant every call passes the parameter, when there is one.
    private static Optional<String> single(List<MethodUse> calls, int parameter) {
        List<Optional<String>> values = calls.stream().map(use -> use.arguments().get(parameter)).distinct().toList();
        return values.size() == 1 ? values.getFirst() : Optional.empty();
    }

    // Whether every call is a call, no method reference, from the class of the method or a class nested in it.
    private boolean local(CompiledClass type, List<MethodUse> calls) {
        return calls.stream().noneMatch(MethodUse::handle) && calls.stream().allMatch(
            use -> this.project.find(use.caller()).map(CompiledClass::host).filter(type.host()::equals).isPresent()
        );
    }

    // Whether the method never stores into the parameter, which would then stand for more than what the callers
    // pass.
    private static boolean kept(MethodModel method, int parameter) {
        MethodTypeDesc type = method.methodTypeSymbol();
        int slot = (method.flags().has(AccessFlag.STATIC) ? 0 : 1) + IntStream.range(0, parameter)
            .map(previous -> TypeKind.from(type.parameterType(previous)).slotSize()).sum();
        return method.code().stream().flatMap(CompoundElement::elementStream).noneMatch(
            element -> switch (element) {
                case StoreInstruction store -> store.slot() == slot;
                case IncrementInstruction increment -> increment.slot() == slot;
                default -> false;
            }
        );
    }

    // Whether the class is declared inside the other, at any depth.
    private boolean nestedIn(String member, String container) {
        return Stream.iterate(
            this.project.find(member).flatMap(CompiledClass::enclosing), Optional::isPresent,
            current -> current.flatMap(this.project::find).flatMap(CompiledClass::enclosing)
        ).flatMap(Optional::stream).anyMatch(container::equals);
    }

    // Whether every value the method returns is the object it was called on, as a chained setter returns it.
    private static boolean returnsItself(MethodModel method) {
        List<Instruction> code = method.code().stream().flatMap(CompoundElement::elementStream)
            .flatMap(MethodRules::instruction).toList();
        List<Integer> returns = IntStream.range(1, code.size())
            .filter(index -> code.get(index).opcode() == Opcode.ARETURN).boxed().toList();
        return !method.flags().has(AccessFlag.STATIC) && !returns.isEmpty() && returns.stream().allMatch(
            index -> code.get(index - 1) instanceof LoadInstruction load && load.slot() == 0
        );
    }

    private static Stream<Instruction> instruction(CodeElement element) {
        return element instanceof Instruction instruction ? Stream.of(instruction) : Stream.empty();
    }

    // The name the source gives a parameter, when the class file keeps it, or its position.
    private static String name(MethodModel method, int parameter) {
        return method.findAttribute(Attributes.methodParameters()).map(MethodParametersAttribute::parameters)
            .filter(parameters -> parameters.size() > parameter).map(parameters -> parameters.get(parameter))
            .flatMap(MethodParameterInfo::name).map(Utf8Entry::stringValue)
            .orElseGet(() -> "#" + (parameter + 1));
    }
}
