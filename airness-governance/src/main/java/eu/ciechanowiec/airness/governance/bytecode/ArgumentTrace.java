package eu.ciechanowiec.airness.governance.bytecode;

import java.lang.classfile.CodeElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.Label;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LabelTarget;
import java.lang.classfile.instruction.NewMultiArrayInstruction;
import java.lang.classfile.instruction.OperatorInstruction;
import java.lang.classfile.instruction.StackInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Reads, from the instructions before a call, which value each argument is, as far as that is certain without
 * running the code.
 *
 * <p>The trace walks back from the call and counts the values each instruction takes and leaves on the stack, until
 * it reaches the instruction that left the argument. Only a constant counts: a literal, {@code null}, or a static
 * field, such as a constant of an enum or a pattern compiled once. Everything else, and every trace that
 * crosses a jump target, an instruction whose count depends on the kind of value or that an argument never holds,
 * or the start of the method, reads as unknown, so an argument is never taken for a constant it might not be.
 *
 * @param elements the code of the calling method
 * @param targets  the labels some jump or handler lands on
 */
record ArgumentTrace(List<CodeElement> elements, Set<Label> targets) {

    private static final Set<Opcode> UNARY = Set.of(
        Opcode.INEG, Opcode.LNEG, Opcode.FNEG, Opcode.DNEG, Opcode.ARRAYLENGTH
    );
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    ArgumentTrace {
        elements = List.copyOf(elements);
        targets = Set.copyOf(targets);
    }

    /**
     * The constant each argument of the call at the given index is.
     *
     * @param index the index of the call among the elements
     * @param type  the type of the method the call names
     * @return for each parameter, its constant or nothing
     */
    List<Optional<String>> arguments(int index, MethodTypeDesc type) {
        int count = type.parameterCount();
        return IntStream.range(0, count).mapToObj(
            parameter -> this.producer(index, count - 1 - parameter)
                .map(constant -> typed(constant, type.parameterType(parameter).descriptorString()))
        ).toList();
    }

    /**
     * Whether the call at the given index drops its result right away.
     *
     * @param index the index of the call among the elements
     * @return whether the next instruction pops the result
     */
    boolean discarded(int index) {
        return this.elements.subList(index + 1, this.elements.size()).stream()
            .filter(Instruction.class::isInstance).map(Instruction.class::cast).findFirst()
            .map(next -> next.opcode() == Opcode.POP || next.opcode() == Opcode.POP2).orElse(false);
    }

    // The constant the instruction that left the value at the given depth below the top of the stack pushed.
    private Optional<String> producer(int index, int depth) {
        Step step = new Step(false, Optional.empty(), depth);
        for (int position = index - 1; position >= 0 && !step.reached(); position--) {
            step = this.back(this.elements.get(position), step.depth());
        }
        return step.constant();
    }

    // One element further back: the depth the value sits at before the element, or what the element tells.
    private Step back(CodeElement element, int depth) {
        return switch (element) {
            case LabelTarget target when this.targets.contains(target.label()) -> Step.UNKNOWN;
            case Instruction instruction -> back(instruction, depth);
            default -> new Step(false, Optional.empty(), depth);
        };
    }

    private static Step back(Instruction instruction, int depth) {
        return effect(instruction).map(effect -> effect.back(instruction, depth)).orElse(Step.UNKNOWN);
    }

    // A constant as the parameter's type reads it: the compiler writes a boolean and a char as a number.
    private static String typed(String constant, String descriptor) {
        if (!NUMBER.matcher(constant).matches()) {
            return constant;
        }
        return switch (descriptor) {
            case "Z" -> "0".equals(constant) ? "false" : "true";
            case "C" -> "'" + (char) Integer.parseInt(constant) + "'";
            default -> constant;
        };
    }

    // How many values the instruction takes from the stack and leaves on it, or nothing when that is not certain.
    private static Optional<Effect> effect(Instruction instruction) {
        return switch (instruction.opcode().kind()) {
            case CONSTANT, LOAD, NEW_OBJECT -> Optional.of(Effect.PUSH);
            case STORE -> Optional.of(Effect.POP);
            case INCREMENT -> Optional.of(Effect.NONE);
            case CONVERT, TYPE_CHECK, NEW_PRIMITIVE_ARRAY, NEW_REF_ARRAY -> Optional.of(Effect.REPLACE);
            case ARRAY_LOAD -> Optional.of(new Effect(2, 1));
            case ARRAY_STORE -> Optional.of(new Effect(3, 0));
            default -> computed(instruction);
        };
    }

    // The effect of an instruction whose counts depend on its operands.
    private static Optional<Effect> computed(Instruction instruction) {
        return switch (instruction) {
            case NewMultiArrayInstruction array -> Optional.of(new Effect(array.dimensions(), 1));
            case OperatorInstruction operator -> Optional.of(new Effect(operands(operator.opcode()), 1));
            case FieldInstruction field -> field(field.opcode());
            case InvokeInstruction call -> Optional.of(Effect.of(call.typeSymbol(), receives(call.opcode())));
            case InvokeDynamicInstruction call -> Optional.of(Effect.of(call.typeSymbol(), false));
            case StackInstruction stack when stack.opcode() == Opcode.DUP -> Optional.of(new Effect(1, 2));
            default -> Optional.empty();
        };
    }

    private static int operands(Opcode opcode) {
        return UNARY.contains(opcode) ? 1 : 2;
    }

    private static boolean receives(Opcode opcode) {
        return opcode != Opcode.INVOKESTATIC;
    }

    private static Optional<Effect> field(Opcode opcode) {
        return switch (opcode) {
            case GETSTATIC -> Optional.of(Effect.PUSH);
            case GETFIELD -> Optional.of(Effect.REPLACE);
            case PUTSTATIC -> Optional.of(Effect.POP);
            default -> Optional.empty();
        };
    }

    /**
     * How many values an instruction takes from the stack and how many it leaves on it.
     *
     * @param taken the values it takes
     * @param left  the values it leaves
     */
    private record Effect(int taken, int left) {

        private static final Effect PUSH = new Effect(0, 1);
        private static final Effect POP = new Effect(1, 0);
        private static final Effect NONE = new Effect(0, 0);
        private static final Effect REPLACE = new Effect(1, 1);

        static Effect of(MethodTypeDesc type, boolean receiver) {
            int taken = type.parameterCount() + (receiver ? 1 : 0);
            return new Effect(taken, "V".equals(type.returnType().descriptorString()) ? 0 : 1);
        }

        // The step back over the instruction, for a value that sits at the given depth after it.
        Step back(Instruction instruction, int depth) {
            if (depth < this.left) {
                return new Step(true, this.left == 1 ? constant(instruction) : Optional.empty(), 0);
            }
            return new Step(false, Optional.empty(), depth + this.taken - this.left);
        }

        private static Optional<String> constant(Instruction instruction) {
            return switch (instruction) {
                case ConstantInstruction constant when constant.opcode() == Opcode.ACONST_NULL -> Optional.of("null");
                case ConstantInstruction constant -> Optional.of(rendered(constant.constantValue()));
                case FieldInstruction field when field.opcode() == Opcode.GETSTATIC ->
                    Optional.of(field.owner().asInternalName().replace('/', '.') + '.' + field.name().stringValue());
                default -> Optional.empty();
            };
        }

        private static String rendered(ConstantDesc value) {
            return switch (value) {
                case String text -> '"' + text + '"';
                case ClassDesc type when type.isClassOrInterface() && !type.packageName().isEmpty() ->
                    type.packageName() + '.' + type.displayName() + ".class";
                case ClassDesc type -> type.displayName() + ".class";
                default -> String.valueOf(value);
            };
        }
    }

    /**
     * Where a walk back from a call stands.
     *
     * @param reached  whether the walk ended: at the instruction that left the value, or where it cannot go on
     * @param constant the constant the value is, when the walk reached the instruction that pushed one
     * @param depth    how far below the top of the stack the value sits before the element the walk stands at
     */
    private record Step(boolean reached, Optional<String> constant, int depth) {

        private static final Step UNKNOWN = new Step(true, Optional.empty(), 0);
    }
}
