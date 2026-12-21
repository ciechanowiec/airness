package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.CompoundElement;
import java.lang.classfile.Label;
import java.lang.classfile.instruction.BranchInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.ExceptionCatch;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LookupSwitchInstruction;
import java.lang.classfile.instruction.SwitchCase;
import java.lang.classfile.instruction.TableSwitchInstruction;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * Reads, from the code of a compiled class, every use its methods make of a method or a field.
 */
@UtilityClass
final class CodeUses {

    private static final Set<DirectMethodHandleDesc.Kind> FIELD_HANDLES = Set.of(
        DirectMethodHandleDesc.Kind.GETTER, DirectMethodHandleDesc.Kind.SETTER,
        DirectMethodHandleDesc.Kind.STATIC_GETTER, DirectMethodHandleDesc.Kind.STATIC_SETTER
    );

    /**
     * Every use the methods of a class make of a method: each call, with what it passes and whether it drops the
     * result, and each method handle, such as a method reference compiles to.
     *
     * @param type the class
     * @return the uses
     */
    static Stream<MethodUse> methodUses(CompiledClass type) {
        return type.methods().stream().flatMap(
            method -> method.code().stream().flatMap(code -> methodUses(type.key(method), code))
        );
    }

    private static Stream<MethodUse> methodUses(MemberKey from, CodeModel code) {
        List<CodeElement> elements = code.elementList();
        ArgumentTrace trace = new ArgumentTrace(elements, targets(code));
        return IntStream.range(0, elements.size()).boxed().flatMap(
            index -> switch (elements.get(index)) {
                case InvokeInstruction call -> Stream.of(
                    new MethodUse(
                        from, new MemberKey(
                            call.owner().asInternalName(), call.name().stringValue(), call.type().stringValue()
                        ), false, trace.discarded(index), trace.arguments(index, call.typeSymbol())
                    )
                );
                case InvokeDynamicInstruction call -> handles(from, call.bootstrapArgs().stream());
                case ConstantInstruction constant -> handles(from, Stream.of(constant.constantValue()));
                default -> Stream.empty();
            }
        );
    }

    private static Stream<MethodUse> handles(MemberKey from, Stream<ConstantDesc> constants) {
        return constants.flatMap(
            constant -> constant instanceof DirectMethodHandleDesc handle && !FIELD_HANDLES.contains(handle.kind())
                ? Stream.of(new MethodUse(from, key(handle), true, false, List.of()))
                : Stream.empty()
        );
    }

    private static MemberKey key(DirectMethodHandleDesc handle) {
        String owner = handle.owner().descriptorString();
        return new MemberKey(
            owner.substring(1, owner.length() - 1), handle.methodName(), handle.lookupDescriptor()
        );
    }

    /**
     * Every read and write the methods of a class make of a field.
     *
     * @param type the class
     * @return the uses
     */
    static Stream<FieldUse> fieldUses(CompiledClass type) {
        return type.methods().stream().flatMap(
            method -> method.code().stream().flatMap(CompoundElement::elementStream)
                .flatMap(element -> element instanceof FieldInstruction field ? Stream.of(field) : Stream.empty())
                .map(
                    field -> new FieldUse(
                        type.key(method), new MemberKey(
                            field.owner().asInternalName(), field.name().stringValue(), field.type().stringValue()
                        )
                    )
                )
        );
    }

    // The labels a jump, a switch or an exception handler lands on, where values on the stack may come from
    // elsewhere.
    private static Set<Label> targets(CodeModel code) {
        Stream<Label> handlers = code.exceptionHandlers().stream().map(ExceptionCatch::handler);
        Stream<Label> jumps = code.elementStream().flatMap(
            element -> switch (element) {
                case BranchInstruction branch -> Stream.of(branch.target());
                case TableSwitchInstruction table -> Stream.concat(
                    Stream.of(table.defaultTarget()), table.cases().stream().map(SwitchCase::target)
                );
                case LookupSwitchInstruction lookup -> Stream.concat(
                    Stream.of(lookup.defaultTarget()), lookup.cases().stream().map(SwitchCase::target)
                );
                default -> Stream.empty();
            }
        );
        return Stream.concat(handlers, jumps).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * One place a method of the build reads or writes a field.
     *
     * @param from   the method the use is in
     * @param target the field as the use names it
     */
    record FieldUse(MemberKey from, MemberKey target) {
    }
}
