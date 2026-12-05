package eu.ciechanowiec.airness.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.Justification;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanExpressionException;
import org.springframework.beans.factory.config.BeanExpressionContext;
import org.springframework.context.expression.StandardBeanExpressionResolver;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * What a ready application answers about the beans its guards name.
 *
 * <p>No chain and no mapping are built here. The question is not what a request reaches but whether an
 * expression could be evaluated at all, which the bean factory alone settles, so each fixture is one
 * context holding the bean a guard delegates to and the type that guards.
 */
@Justification(
    "Spring and the evidence reach these fixtures by reflection, so a private nested fixture leaves its methods"
        + " unused to the compiler, and the package of the tests has no room for them as files of their own."
)
@SuppressWarnings("PackageVisibleInnerClass")
class SpringGuardBeansTest {

    private static final String CLEARANCE = "clearance";

    private static GenericApplicationContext delegating(Class<?> guarded) {
        GenericApplicationContext context = new GenericApplicationContext();
        context.registerBean(CLEARANCE, Clearance.class);
        context.registerBean("permission.bean", Clearance.class);
        context.registerBean("permission''bean", Clearance.class);
        context.registerBean("withheld", Withheld.class);
        context.registerBean(guarded);
        context.refresh();
        return context;
    }

    private static GenericApplicationContext closed(GenericApplicationContext context) {
        context.close();
        return context;
    }

    private static List<String> unresolved(GenericApplicationContext context) {
        return SpringGuardBeans.unresolved(context, Set.of(SpringEndpointFixtures.ROOT));
    }

    @Test
    void preservesTheQuotedBeanNameThatSpelResolves() {
        try (GenericApplicationContext context = delegating(QuotedGuards.class)) {
            assertEquals(
                true,
                new StandardBeanExpressionResolver().evaluate(
                    "#{ @'permission''bean' != null }", new BeanExpressionContext(context.getBeanFactory(), null)
                )
            );
            assertTrue(unresolved(context).isEmpty());
        }
    }

    @Test
    void distinguishesLiteralAtSignsFromQuotedAndUnquotedBeanReferences() {
        try (GenericApplicationContext context = delegating(QuotedGuards.class)) {
            assertTrue(unresolved(context).isEmpty());
        }
    }

    @Test
    void reportsARealMissingQuotedBeanBesideALiteralEmailAddress() {
        try (GenericApplicationContext context = delegating(MissingQuotedGuard.class)) {
            assertEquals(
                List.of("guard-bean missing.bean " + MissingQuotedGuard.class.getName() + "#reached"),
                unresolved(context)
            );
        }
    }

    @Test
    void readsNothingOutOfAContextThatIsNotActive() {
        try (GenericApplicationContext context = closed(delegating(Misdirected.class))) {
            assertTrue(
                unresolved(context).isEmpty(), "a context that is not active is not a context anything can be asked of"
            );
        }
    }

    @Test
    void passesOverAGuardThatNamesNoBeanAtAll() {
        try (GenericApplicationContext context = delegating(Guarded.class)) {
            assertTrue(
                unresolved(context).isEmpty(),
                "a guard asking only for a role delegates to nothing and has nothing to resolve"
            );
        }
    }

    @Test
    void passesOverAGuardWhoseBeanAndCallBothResolve() {
        try (GenericApplicationContext context = delegating(Delegating.class)) {
            assertTrue(
                unresolved(context).isEmpty(),
                "an expression the container could evaluate is not a finding"
            );
        }
    }

    @Test
    void reportsAGuardNamingABeanTheApplicationDoesNotDeclare() {
        try (GenericApplicationContext context = delegating(Misdirected.class)) {
            assertEquals(1, unresolved(context).size());
        }
    }

    @Test
    void namesTheBeanTheGuardAskedForAndTheTypeThatAskedForIt() {
        try (GenericApplicationContext context = delegating(Misdirected.class)) {
            String reported = unresolved(context).getFirst();
            assertTrue(
                reported.contains("clearence") && reported.contains(Misdirected.class.getName()),
                "a reader is told which name was written and where to go and change it"
            );
        }
    }

    @Test
    void reportsAGuardCallingAMethodTheBeanItNamesDoesNotAnswerTo() {
        try (GenericApplicationContext context = delegating(Miscalled.class)) {
            String reported = unresolved(context).getFirst();
            assertTrue(
                reported.contains("grantd") && reported.contains("#reached"),
                "the method that was called and the method that guards are both named"
            );
        }
    }

    @Test
    void reportsAGuardCallingAMethodTheBeanDeclaresButDoesNotMakePublic() {
        try (GenericApplicationContext context = delegating(Withholding.class)) {
            assertEquals(
                List.of("guard-call withheld.granted " + Withholding.class.getName() + "#reached"),
                unresolved(context)
            );
        }
    }

    @Test
    void readsANarrowerThanPublicMethodAsOneTheEngineCannotCall() {
        try (GenericApplicationContext context = delegating(Withholding.class)) {
            BeanExpressionContext evaluated = new BeanExpressionContext(context.getBeanFactory(), null);
            StandardBeanExpressionResolver resolver = new StandardBeanExpressionResolver();
            assertThrows(
                BeanExpressionException.class,
                () -> resolver.evaluate("#{ @withheld.granted('x') }", evaluated),
                "the engine resolves a call against public methods alone"
            );
        }
    }

    @Test
    void passesOverAReferenceThatCallsNothing() {
        try (GenericApplicationContext context = delegating(Reading.class)) {
            assertTrue(
                unresolved(context).isEmpty(),
                "a property is reached through a name the engine derives rather than the one written"
            );
        }
    }

    @Test
    void passesOverABeanDeclaredOutsideTheRootsTheApplicationNames() {
        try (GenericApplicationContext context = delegating(Misdirected.class)) {
            assertTrue(
                SpringGuardBeans.unresolved(context, Set.of("com.example")).isEmpty(),
                "a guard the application did not write is resolved against a context this one cannot see"
            );
        }
    }

    /**
     * A type whose guard names a bean the application declares and calls a method that bean answers to,
     * which is the shape nothing is reported about.
     */
    static final class Delegating {

        @PreAuthorize("@clearance.granted(#reference)")
        String reached(String reference) {
            return reference.strip();
        }
    }

    /**
     * A type whose guard names a bean the application does declare and calls a method that bean does not
     * answer to, which is the second of the two ways a guard fails to resolve.
     */
    static final class Miscalled {

        @PreAuthorize("@clearance.grantd(#reference)")
        String reached(String reference) {
            return reference.strip();
        }
    }

    /**
     * A type whose guard names a bean the application declares nothing under, written on the type so that
     * a guard governing every method of one is read as well as a guard written on a single method.
     */
    @PreAuthorize("@clearence.granted('reference')")
    static final class Misdirected {

        String reached(String reference) {
            return reference.strip();
        }
    }

    /**
     * A genuine missing bean with a quoted name beside a literal at sign.
     */
    static final class MissingQuotedGuard {

        @PreAuthorize("@'missing.bean'.allowed('person@example.com')")
        String reached(String name) {
            return name;
        }
    }

    /**
     * Literal at signs and quoted bean references in real security annotations.
     */
    static final class QuotedGuards {

        @PreAuthorize("authentication.name == 'person@example.com'")
        String email(String name) {
            return name;
        }

        @PreAuthorize(
            "authentication.name == 'person''@example.com' or authentication.name == \"person\"\"@example.com\""
        )
        String escaped(String name) {
            return name;
        }

        @PreAuthorize("@clearance.granted('person@example.com')")
        String delegated(String name) {
            return name;
        }

        @PreAuthorize("@'permission.bean'.granted('person@example.com') and @\"permission.bean\".open")
        String quoted(String name) {
            return name;
        }

        @PreAuthorize("@'permission''bean' != null")
        String escapedBean(String name) {
            return name;
        }
    }

    /**
     * A bean whose deciding method is narrower than public. The expression engine resolves a call against
     * public methods alone, so a guard calling this one fails on its first evaluation.
     */
    static final class Withheld {

        private final String library;

        Withheld() {
            this.library = Withheld.class.getSimpleName();
        }

        boolean granted(String reference) {
            return this.library.equals(reference);
        }
    }

    /**
     * A type whose guard calls a method the bean it names declares without making it public, which the
     * expression engine cannot call.
     */
    static final class Withholding {

        @PreAuthorize("@withheld.granted(#reference)")
        String reached(String reference) {
            return reference.strip();
        }
    }
}
