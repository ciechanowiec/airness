package eu.ciechanowiec.airness.errorprone.spring;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.BugChecker.IdentifierTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.LambdaExpressionTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.MemberReferenceTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.MemberSelectTreeMatcher;
import com.google.errorprone.bugpatterns.BugChecker.MethodInvocationTreeMatcher;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.matchers.Matcher;
import com.google.errorprone.matchers.method.MethodMatchers;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Symbol;
import eu.ciechanowiec.airness.errorprone.KnownTypes;
import eu.ciechanowiec.airness.errorprone.SourceSets;
import java.io.Serial;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Signs people in at an identity provider through OpenID Connect rather than against passwords the application
 * keeps.
 *
 * <p>An application that checks a password itself owes everything around it: storing the password, limiting
 * failed attempts, locking an account, concealing which accounts exist, resetting a forgotten password and
 * ending the access of a person who has left. An identity provider already owes all of it, and an application
 * that delegates the sign-in to one through {@code oauth2Login} owes none of it. Reported in production code
 * are a call or a method reference to {@code HttpSecurity.formLogin} and {@code HttpSecurity.httpBasic}, and
 * every use of a user-details service, a user-details manager, a password encoder or a
 * {@code DaoAuthenticationProvider}, or of a subtype of one: a reference to the type, a call on a value of it, a
 * call returning one, and a lambda or a method reference implementing one. An import is not reported, the
 * reference it serves is. Test sources are passed over, and the check admits no suppression.
 */
@BugPattern(
    summary = "Delegate sign-in to an identity provider through OpenID Connect with oauth2Login from"
        + " spring-boot-starter-oauth2-client, rather than signing people in with form login, HTTP Basic, a"
        + " user-details service or a password encoder",
    severity = BugPattern.SeverityLevel.ERROR,
    suppressionAnnotations = {}
)
public final class AirnessSpringSignInIsDelegated extends BugChecker
                                                  implements IdentifierTreeMatcher, MemberSelectTreeMatcher,
                                                  MethodInvocationTreeMatcher, MemberReferenceTreeMatcher,
                                                  LambdaExpressionTreeMatcher {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final List<String> NATIVE_SIGN_IN = List.of(
        "org.springframework.security.core.userdetails.UserDetailsService",
        "org.springframework.security.provisioning.UserDetailsManager",
        "org.springframework.security.provisioning.InMemoryUserDetailsManager",
        "org.springframework.security.provisioning.JdbcUserDetailsManager",
        "org.springframework.security.crypto.password.PasswordEncoder",
        "org.springframework.security.authentication.dao.DaoAuthenticationProvider"
    );

    private static final Matcher<ExpressionTree> NATIVE_LOGIN = MethodMatchers.instanceMethod()
        .onDescendantOf("org.springframework.security.config.annotation.web.builders.HttpSecurity")
        .namedAnyOf("formLogin", "httpBasic");

    @Override
    public Description matchIdentifier(IdentifierTree identifier, VisitorState state) {
        return this.judgeType(identifier, state);
    }

    @Override
    public Description matchMemberSelect(MemberSelectTree select, VisitorState state) {
        return this.judgeType(select, state);
    }

    @Override
    public Description matchMethodInvocation(MethodInvocationTree call, VisitorState state) {
        return this.judgeCall(call, ASTHelpers.getReceiver(call), state);
    }

    @Override
    public Description matchMemberReference(MemberReferenceTree reference, VisitorState state) {
        return this.judgeCall(reference, reference.getQualifierExpression(), state);
    }

    @Override
    public Description matchLambdaExpression(LambdaExpressionTree lambda, VisitorState state) {
        return this.report(lambda, SourceSets.production(state) && nativeSignIn(lambda, state));
    }

    private Description judgeType(Tree reference, VisitorState state) {
        boolean imported = Optional.ofNullable(state.findEnclosing(ImportTree.class)).isPresent();
        boolean named = Optional.ofNullable(ASTHelpers.getSymbol(reference))
            .filter(AirnessSpringSignInIsDelegated::isType)
            .filter(symbol -> KnownTypes.isAnyOf(symbol.type, NATIVE_SIGN_IN, state))
            .isPresent();
        return this.report(reference, !imported && SourceSets.production(state) && named);
    }

    // A call is reported where it signs in natively, acts on a value of a reported type, or hands one out. A
    // receiver naming a type rather than a value is left to the reference to that type, which is reported once.
    private Description judgeCall(ExpressionTree call, @Nullable ExpressionTree receiver, VisitorState state) {
        boolean onValue = Optional.ofNullable(receiver)
            .filter(AirnessSpringSignInIsDelegated::isValue)
            .filter(target -> nativeSignIn(target, state))
            .isPresent();
        boolean signsIn = NATIVE_LOGIN.matches(call, state) || onValue || nativeSignIn(call, state);
        return this.report(call, SourceSets.production(state) && signsIn);
    }

    private Description report(Tree tree, boolean reported) {
        return reported ? this.describeMatch(tree) : Description.NO_MATCH;
    }

    private static boolean nativeSignIn(Tree tree, VisitorState state) {
        return KnownTypes.isAnyOf(ASTHelpers.getType(tree), NATIVE_SIGN_IN, state);
    }

    private static boolean isValue(ExpressionTree expression) {
        return Optional.ofNullable(ASTHelpers.getSymbol(expression))
            .filter(AirnessSpringSignInIsDelegated::isType)
            .isEmpty();
    }

    private static boolean isType(Symbol symbol) {
        return symbol.getKind().isClass() || symbol.getKind().isInterface();
    }
}
