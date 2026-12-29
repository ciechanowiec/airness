package eu.ciechanowiec.airness.errorprone.inference;

import com.google.errorprone.VisitorState;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.TypeTag;
import com.sun.tools.javac.comp.Attr;
import com.sun.tools.javac.comp.AttrContext;
import com.sun.tools.javac.comp.Enter;
import com.sun.tools.javac.comp.Env;
import com.sun.tools.javac.comp.MemberEnter;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.tree.TreeCopier;
import com.sun.tools.javac.tree.TreeInfo;
import com.sun.tools.javac.tree.TreeMaker;
import com.sun.tools.javac.tree.TreeScanner;
import com.sun.tools.javac.util.List;
import com.sun.tools.javac.util.Names;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

/**
 * Answers whether a generic method call infers, without its written type arguments, the very types they name.
 *
 * <p>The body of the enclosing method is copied, the copy of the call loses its type arguments, and the
 * compiler attributes the copy speculatively, as it does to answer a scope lookup, so the compilation itself
 * is left untouched. The copy is attributed as the body of a lambda returning the method's result type, which
 * gives each {@code return} the target the method gives it, and a variable or lambda parameter whose type the
 * compiler inferred has it inferred again. The type arguments are redundant when the copy of the call then has
 * the same instantiated signature and the call it is an argument of, if any, still selects the same method. A
 * body declaring a class is not copied, so a call there is never judged redundant.
 */
@UtilityClass
final class WitnessFreeInference {

    private static final String RESULT = "returned$";

    private static final Set<JCTree.Tag> CALLS = Set.of(JCTree.Tag.APPLY, JCTree.Tag.NEWCLASS);

    /**
     * Whether removing the type arguments of a call leaves what the compiler infers for it unchanged.
     *
     * @param call  the call with written type arguments
     * @param state the visitor state at the call
     * @return whether the call infers the same signature and its enclosing call the same method without them
     */
    static boolean inferredAlike(MethodInvocationTree call, VisitorState state) {
        Optional<JCTree.JCMethodDecl> method = Optional.ofNullable(state.findEnclosing(MethodTree.class))
            .map(JCTree.JCMethodDecl.class::cast);
        Optional<Survey> survey = method.map(declaration -> new Survey(declaration.body)).filter(Survey::copyable);
        return survey.isPresent()
            && attributedAlike((JCTree.JCMethodInvocation) call, method.orElseThrow(), survey.orElseThrow(), state);
    }

    private static boolean attributedAlike(
        JCTree.JCMethodInvocation call, JCTree.JCMethodDecl method, Survey survey, VisitorState state
    ) {
        TreeMaker maker = TreeMaker.instance(state.context)
            .forToplevel((JCTree.JCCompilationUnit) state.getPath().getCompilationUnit());
        Optional<JCTree> consumer = consumer(state.getPath());
        Set<Integer> wanted = new HashSet<>(Set.of(call.pos));
        consumer.ifPresent(enclosing -> wanted.add(enclosing.pos));
        JCTree.JCBlock copy = new TreeCopier<@Nullable Void>(maker).copy(method.body);
        Restoration restoration = new Restoration(survey, maker, wanted);
        restoration.scan(copy);
        JCTree.JCMethodInvocation copiedCall = restoration.found(call.pos)
            .map(JCTree.JCMethodInvocation.class::cast)
            .orElseThrow();
        copiedCall.typeargs = List.nil();
        Env<AttrContext> classScope = Enter.instance(state.context).getClassEnv(method.sym.enclClass());
        Env<AttrContext> methodScope = MemberEnter.instance(state.context).getMethodEnv(method, classScope);
        Attr.instance(state.context).attribStatToTree(wrapped(copy, method, maker, state), methodScope, null);
        boolean sameSignature = Optional.ofNullable(copiedCall.meth.type)
            .filter(inferred -> !inferred.isErroneous())
            .filter(inferred -> state.getTypes().isSameType(call.meth.type, inferred))
            .isPresent();
        return sameSignature && consumer.map(enclosing -> sameMethod(enclosing, restoration)).orElse(true);
    }

    private static boolean sameMethod(JCTree enclosing, Restoration restoration) {
        return restoration.found(enclosing.pos)
            .map(TreeInfo::symbolFor)
            .filter(selected -> selected.equals(TreeInfo.symbolFor(enclosing)))
            .isPresent();
    }

    /**
     * The local that holds the copied body as a lambda, whose returns then have the method's result type as
     * their target.
     */
    private static JCTree wrapped(
        JCTree.JCBlock body, JCTree.JCMethodDecl method, TreeMaker maker, VisitorState state
    ) {
        Type result = method.sym.getReturnType();
        Type target = result.hasTag(TypeTag.VOID) ? known("java.lang.Runnable", state) : supplierOf(result, state);
        return maker.at(body.pos).VarDef(
            maker.Modifiers(0), Names.instance(state.context).fromString(RESULT), maker.Type(target),
            maker.Lambda(List.nil(), body)
        );
    }

    private static Type supplierOf(Type result, VisitorState state) {
        Type boxed = result.isPrimitive() ? state.getTypes().boxedClass(result).type : result;
        return new Type.ClassType(Type.noType, List.of(boxed), known("java.util.function.Supplier", state).tsym);
    }

    private static Type known(String name, VisitorState state) {
        return Optional.ofNullable(state.getTypeFromString(name)).orElseThrow();
    }

    private static Optional<JCTree> consumer(TreePath path) {
        TreePath parent = path.getParentPath();
        while (parent.getLeaf() instanceof ParenthesizedTree) {
            parent = parent.getParentPath();
        }
        return Optional.of(parent.getLeaf())
            .filter(leaf -> leaf instanceof MethodInvocationTree || leaf instanceof NewClassTree)
            .map(JCTree.class::cast);
    }

    /**
     * What attribution changed in the original body that a copy must undo: the positions of the variables
     * declared with {@code var} and of the lambdas whose parameters have no written type, and whether the body
     * declares a class, which a speculative attribution would enter a second time.
     */
    private static final class Survey extends TreeScanner {

        private final Set<Integer> inferredVariables;

        private final Set<Integer> implicitLambdas;

        private final AtomicBoolean declaresClass;

        Survey(JCTree body) {
            this.inferredVariables = new HashSet<>();
            this.implicitLambdas = new HashSet<>();
            this.declaresClass = new AtomicBoolean();
            this.scan(body);
        }

        boolean copyable() {
            return !this.declaresClass.get();
        }

        boolean declaredWithoutType(JCTree.JCVariableDecl variable) {
            return this.inferredVariables.contains(variable.pos);
        }

        boolean implicitlyTyped(JCTree.JCLambda lambda) {
            return this.implicitLambdas.contains(lambda.pos);
        }

        @Override
        public void visitClassDef(JCTree.JCClassDecl tree) {
            this.declaresClass.set(true);
        }

        @Override
        public void visitVarDef(JCTree.JCVariableDecl tree) {
            Optional.of(tree).filter(JCTree.JCVariableDecl::declaredUsingVar)
                .ifPresent(variable -> this.inferredVariables.add(variable.pos));
            super.visitVarDef(tree);
        }

        @Override
        public void visitLambda(JCTree.JCLambda tree) {
            Optional.of(tree).filter(lambda -> lambda.paramKind == JCTree.JCLambda.ParameterKind.IMPLICIT)
                .ifPresent(lambda -> this.implicitLambdas.add(lambda.pos));
            super.visitLambda(tree);
        }
    }

    /**
     * Gives a copied body back the inferred types the original was written with, and finds in it the copies
     * of the calls a judgement compares.
     */
    private static final class Restoration extends TreeScanner {

        private final Survey survey;

        private final TreeMaker maker;

        private final Set<Integer> wanted;

        private final Map<Integer, JCTree> calls;

        Restoration(Survey survey, TreeMaker maker, Set<Integer> wanted) {
            this.survey = survey;
            this.maker = maker;
            this.wanted = wanted;
            this.calls = new HashMap<>();
        }

        Optional<JCTree> found(int position) {
            return Optional.ofNullable(this.calls.get(position));
        }

        @Override
        public void scan(@Nullable JCTree tree) {
            Optional.ofNullable(tree)
                .filter(call -> CALLS.contains(call.getTag()) && this.wanted.contains(call.pos))
                .ifPresent(call -> this.calls.putIfAbsent(call.pos, call));
            super.scan(tree);
        }

        @Override
        public void visitBlock(JCTree.JCBlock tree) {
            tree.stats = tree.stats.map(this::statement);
            super.visitBlock(tree);
        }

        @Override
        public void visitForLoop(JCTree.JCForLoop tree) {
            tree.init = tree.init.map(this::statement);
            super.visitForLoop(tree);
        }

        @Override
        public void visitForeachLoop(JCTree.JCEnhancedForLoop tree) {
            tree.var = this.variable(tree.var);
            super.visitForeachLoop(tree);
        }

        @Override
        public void visitTry(JCTree.JCTry tree) {
            tree.resources = tree.resources.map(this::resource);
            super.visitTry(tree);
        }

        @Override
        public void visitBindingPattern(JCTree.JCBindingPattern tree) {
            tree.var = this.variable(tree.var);
            super.visitBindingPattern(tree);
        }

        @Override
        public void visitLambda(JCTree.JCLambda tree) {
            if (this.survey.implicitlyTyped(tree)) {
                tree.params = tree.params.map(
                    parameter -> this.maker.at(parameter.pos).VarDef(parameter.mods, parameter.name, null, null)
                );
                tree.paramKind = JCTree.JCLambda.ParameterKind.IMPLICIT;
            }
            super.visitLambda(tree);
        }

        private JCTree.JCStatement statement(JCTree.JCStatement statement) {
            return statement instanceof JCTree.JCVariableDecl declared ? this.variable(declared) : statement;
        }

        private JCTree resource(JCTree resource) {
            return resource instanceof JCTree.JCVariableDecl declared ? this.variable(declared) : resource;
        }

        private JCTree.JCVariableDecl variable(JCTree.JCVariableDecl variable) {
            return this.survey.declaredWithoutType(variable)
                ? this.maker.at(variable.pos).VarDef(variable.mods, variable.name, null, variable.init, true)
                : variable;
        }
    }
}
