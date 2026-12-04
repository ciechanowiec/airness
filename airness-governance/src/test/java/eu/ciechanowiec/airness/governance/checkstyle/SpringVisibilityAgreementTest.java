package eu.ciechanowiec.airness.governance.checkstyle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.CheckstyleRule;
import eu.ciechanowiec.airness.governance.PmdRule;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpringVisibilityAgreementTest {

    private static final String TRANSACTIONAL = "AirnessSpringTransactionalIsPublic";
    private static final String LISTENER = "AirnessSpringEventListenerIsPublic";
    private static final String NON_PUBLIC_TYPE = "PublicMemberInNonPublicType";
    private static final String PACKAGE_BEAN = """
        package example;
        @Component
        class Ledger {
            @Transactional(readOnly = false)
            public void record(String entry) {
            }
            @EventListener
            public void opened(Opened opened) {
            }
            @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
            public void closing(Closing closing) {
            }
        }
        """;

    @Test
    void acceptsAPackagePrivateBeanWithPublicProxiedMethodsInBothTools(@TempDir Path directory) {
        assertEquals(0, CheckstyleRule.findings(directory, PACKAGE_BEAN, TRANSACTIONAL));
        assertEquals(0, CheckstyleRule.findings(directory, PACKAGE_BEAN, LISTENER));
        assertEquals(
            0, PmdRule.inspect(directory, NON_PUBLIC_TYPE, PACKAGE_BEAN).getViolations().size(),
            "the Spring rules decide the visibility of the methods they govern"
        );
    }

    @Test
    void stillReportsAnyOtherPublicMemberOfAPackagePrivateType(@TempDir Path directory) {
        String source = PACKAGE_BEAN.replace("@EventListener\n", "");
        assertEquals(1, PmdRule.inspect(directory, NON_PUBLIC_TYPE, source).getViolations().size());
    }

    @Test
    void acceptsATransactionalMethodOfAnInterfaceWithoutTheRedundantKeyword(@TempDir Path directory) {
        String source = """
            package example;
            interface Entries extends Repository<Entry, Long> {
                @Transactional(readOnly = false)
                void deleteByName(String name);
            }
            """;
        assertEquals(0, CheckstyleRule.findings(directory, source, TRANSACTIONAL));
    }

    @Test
    void stillReportsANonPublicTransactionalMethodOfAClass(@TempDir Path directory) {
        String source = PACKAGE_BEAN.replace("public void record", "void record");
        assertEquals(1, CheckstyleRule.findings(directory, source, TRANSACTIONAL));
    }
}
