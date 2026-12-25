package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.TypeCastTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.TypeCastTree;
import com.sun.tools.javac.code.Type;
import java.io.Serial;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.type.TypeKind;
import org.jspecify.annotations.Nullable;

/**
 * Narrows a {@code long} or a floating-point value only in a way that keeps the value or says what it drops.
 *
 * <p>A cast from {@code long} to {@code int}, {@code short}, {@code byte} or {@code char} keeps the low bits
 * and discards the rest, so a value out of the target's range arrives as an unrelated number, often with the
 * opposite sign, and nothing reports it. {@link Math#toIntExact} narrows the same value and throws when it does
 * not fit. A cast from {@code float} or {@code double} to an integral type drops the fraction toward zero, which
 * reads like rounding but is not, and {@link Math#floor}, {@link Math#ceil}, {@link Math#round} or
 * {@link Math#rint} states which of those the code means.
 *
 * <p>{@link java.util.zip.CRC32}, {@link java.util.zip.CRC32C} and {@link java.util.zip.Adler32} answer an unsigned
 * 32-bit value in a {@code long}, so its cast to {@code int} keeps every bit, while {@link Math#toIntExact} would
 * throw for the upper half of its range. That cast passes. Another {@link java.util.zip.Checksum}, and a variable
 * declared as that interface, may hold 64 bits, so its cast is reported. An unsigned value is narrowed by
 * {@link Integer#parseUnsignedInt(String)}, which throws when the value needs more than 32 bits.
 *
 * <p>A constant the target type holds passes, and so does the result of one of those rounding methods, whose
 * caller has already said how the value is rounded. The casts between the integral types narrower than
 * {@code long}, which byte and character handling writes on purpose, and the cast from {@code double} to
 * {@code float}, whose only effect is the precision it names, are not read.
 */
@BugPattern(
    summary = "Narrow a long or a floating-point value in a way that keeps it or says what it drops, rather than"
        + " with a cast that drops it silently",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessNarrowingCastKeepsTheValue extends BugChecker implements TypeCastTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Set<TypeKind> INTEGRAL = Set.of(
        TypeKind.LONG, TypeKind.INT, TypeKind.SHORT, TypeKind.BYTE, TypeKind.CHAR
    );

    private static final Map<TypeKind, Range> RANGES = Map.of(
        TypeKind.LONG, new Range(Long.MIN_VALUE, Long.MAX_VALUE),
        TypeKind.INT, new Range(Integer.MIN_VALUE, Integer.MAX_VALUE),
        TypeKind.SHORT, new Range(Short.MIN_VALUE, Short.MAX_VALUE),
        TypeKind.BYTE, new Range(Byte.MIN_VALUE, Byte.MAX_VALUE),
        TypeKind.CHAR, new Range(Character.MIN_VALUE, Character.MAX_VALUE)
    );

    private static final Matcher<ExpressionTree> ROUNDED = MethodMatchers.staticMethod()
        .onClassAny("java.lang.Math", "java.lang.StrictMath")
        .namedAnyOf("floor", "ceil", "round", "rint");

    private static final Matcher<ExpressionTree> CHECKSUM = MethodMatchers.instanceMethod()
        .onExactClassAny("java.util.zip.CRC32", "java.util.zip.CRC32C", "java.util.zip.Adler32")
        .named("getValue")
        .withNoParameters();

    private static final String WRAPPED = "Narrow the long with Math.toIntExact, which throws when the value does"
        + " not fit, or an unsigned 32-bit value with Integer.parseUnsignedInt(Long.toString(value)), rather than"
        + " with a cast that wraps it into an unrelated number";

    private static final String TRUNCATED = "Say how the fraction goes with Math.floor, Math.ceil, Math.round or"
        + " Math.rint rather than with a cast that drops it toward zero";

    @Override
    public Description matchTypeCast(TypeCastTree cast, VisitorState state) {
        TypeKind target = kind(ASTHelpers.getType(cast.getType()));
        ExpressionTree operand = ASTHelpers.stripParentheses(cast.getExpression());
        TypeKind source = kind(ASTHelpers.getType(operand));
        boolean lossy = narrows(source, target) && !keeps(operand, target, state);
        String message = source == TypeKind.LONG ? WRAPPED : TRUNCATED;
        return lossy ? this.buildDescription(cast).setMessage(message).build() : Description.NO_MATCH;
    }

    private static boolean narrows(TypeKind source, TypeKind target) {
        boolean fromLong = source == TypeKind.LONG && target != TypeKind.LONG;
        boolean fromFloating = source == TypeKind.DOUBLE || source == TypeKind.FLOAT;
        return (fromLong || fromFloating) && INTEGRAL.contains(target);
    }

    private static boolean keeps(ExpressionTree operand, TypeKind target, VisitorState state) {
        boolean checksum = target == TypeKind.INT && CHECKSUM.matches(operand, state);
        return checksum || ROUNDED.matches(operand, state) || fits(operand, target);
    }

    private static boolean fits(ExpressionTree operand, TypeKind target) {
        return Optional.ofNullable(ASTHelpers.constValue(operand, Number.class))
            .filter(value -> Double.isFinite(value.doubleValue()))
            .map(value -> new BigDecimal(value.toString()))
            .flatMap(value -> Optional.ofNullable(RANGES.get(target)).filter(range -> range.holds(value)))
            .isPresent();
    }

    private static TypeKind kind(@Nullable Type type) {
        return Optional.ofNullable(type).map(Type::getKind).orElse(TypeKind.NONE);
    }

    private record Range(long lowest, long highest) {

        boolean holds(BigDecimal value) {
            return value.stripTrailingZeros().scale() <= 0 && value.compareTo(BigDecimal.valueOf(this.lowest)) >= 0
                && value.compareTo(BigDecimal.valueOf(this.highest)) <= 0;
        }
    }
}
