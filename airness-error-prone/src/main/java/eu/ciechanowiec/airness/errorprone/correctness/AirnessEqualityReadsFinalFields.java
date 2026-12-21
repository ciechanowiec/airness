package eu.ciechanowiec.airness.errorprone.correctness;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.MethodTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.TypeTag;
import java.io.Serial;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.ElementKind;
import org.jspecify.annotations.Nullable;

/**
 * Bases equality, hashing and natural ordering on fields that cannot change.
 *
 * <p>An {@code equals}, {@code hashCode} or {@code compareTo} that reads a field the object can reassign
 * answers differently once the field changes. An object changed after it went into a {@link HashSet}, a
 * {@code HashMap} key or a {@code TreeSet} then sits in the wrong bucket or branch: the collection no longer
 * finds it, and keeps it alongside an equal object. Making the field {@code final}, or basing the method on
 * fields that are, keeps the answer fixed for the object's life.
 *
 * <p>The check reads the methods an author wrote and the instance fields of their own class. A field the
 * method itself assigns, such as a cached hash, passes. A persistent entity, embeddable or mapped superclass
 * passes, because the persistence provider assigns its fields through reflection after construction and
 * cannot have them {@code final}.
 */
@BugPattern(
    summary = "Base equals, hashCode and compareTo on final fields, which cannot change while a collection holds"
        + " the object",
    severity = BugPattern.SeverityLevel.ERROR
)
public final class AirnessEqualityReadsFinalFields extends BugChecker implements MethodTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final List<String> PERSISTENT = List.of(
        "jakarta.persistence.Entity", "jakarta.persistence.Embeddable", "jakarta.persistence.MappedSuperclass",
        "javax.persistence.Entity", "javax.persistence.Embeddable", "javax.persistence.MappedSuperclass"
    );

    @Override
    public Description matchMethod(MethodTree method, VisitorState state) {
        Symbol.MethodSymbol symbol = ASTHelpers.getSymbol(method);
        Optional.ofNullable(method.getBody())
            .filter(_ -> judged(symbol, state))
            .ifPresent(body -> this.report(body, symbol, state));
        return Description.NO_MATCH;
    }

    private void report(Tree body, Symbol.MethodSymbol method, VisitorState state) {
        Fields fields = new Fields(method.enclClass());
        fields.scan(body, null);
        fields.unassigned().forEach((field, reference) -> state.reportMatch(this.describe(method, field, reference)));
    }

    private Description describe(Symbol.MethodSymbol method, Symbol field, Tree reference) {
        String message = "%s reads the field %s, which can change, so make it final".formatted(
            method.getSimpleName(), field.getSimpleName()
        );
        return this.buildDescription(reference).setMessage(message).build();
    }

    private static boolean judged(Symbol.MethodSymbol method, VisitorState state) {
        Symbol.ClassSymbol owner = method.enclClass();
        return equality(method, state) && !Members.generated(method, state)
            && PERSISTENT.stream().noneMatch(annotation -> ASTHelpers.hasAnnotation(owner, annotation, state));
    }

    private static boolean equality(Symbol.MethodSymbol method, VisitorState state) {
        String name = method.getSimpleName().toString();
        boolean takesAnObject = method.getParameters().size() == 1
            && ASTHelpers.isSameType(method.getParameters().getFirst().asType(), state.getSymtab().objectType, state);
        boolean equals = "equals".equals(name) && takesAnObject && method.getReturnType().hasTag(TypeTag.BOOLEAN);
        boolean hash = "hashCode".equals(name) && method.getParameters().isEmpty()
            && method.getReturnType().hasTag(TypeTag.INT);
        return equals || hash || Members.comparesToAnother(method, state);
    }

    private static final class Fields extends TreeScanner<@Nullable Void, @Nullable Void> {

        private final Symbol.ClassSymbol owner;
        private final Map<Symbol, Tree> read;
        private final Set<Symbol> assigned;

        Fields(Symbol.ClassSymbol owner) {
            this.owner = owner;
            this.read = new LinkedHashMap<>();
            this.assigned = new HashSet<>();
        }

        @Override
        public @Nullable Void visitIdentifier(IdentifierTree identifier, @Nullable Void unused) {
            this.note(identifier);
            return super.visitIdentifier(identifier, null);
        }

        @Override
        public @Nullable Void visitMemberSelect(MemberSelectTree select, @Nullable Void unused) {
            this.note(select);
            return super.visitMemberSelect(select, null);
        }

        @Override
        public @Nullable Void visitAssignment(AssignmentTree assignment, @Nullable Void unused) {
            this.assign(assignment.getVariable());
            return super.visitAssignment(assignment, null);
        }

        @Override
        public @Nullable Void visitCompoundAssignment(CompoundAssignmentTree assignment, @Nullable Void unused) {
            this.assign(assignment.getVariable());
            return super.visitCompoundAssignment(assignment, null);
        }

        Map<Symbol, Tree> unassigned() {
            Map<Symbol, Tree> unassigned = new LinkedHashMap<>(this.read);
            unassigned.keySet().removeAll(this.assigned);
            return unassigned;
        }

        private void note(ExpressionTree reference) {
            Optional.ofNullable(ASTHelpers.getSymbol(reference))
                .filter(this::mutable)
                .ifPresent(field -> this.read.putIfAbsent(field, reference));
        }

        private boolean mutable(Symbol field) {
            boolean instance = (field.flags() & (Flags.STATIC | Flags.FINAL)) == 0;
            return instance && field.getKind() == ElementKind.FIELD && this.owner.equals(field.owner);
        }

        private void assign(ExpressionTree variable) {
            Optional.ofNullable(ASTHelpers.getSymbol(variable)).ifPresent(this.assigned::add);
        }
    }
}
