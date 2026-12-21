package eu.ciechanowiec.airness.it.scanners;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@Tag("scanners")
@ResourceLock("scanners")
class SpringParentScannersTest {

    private static final String JAVA_PARENT = "<artifactId>airness-parent-java</artifactId>";
    private static final String SPRING_PARENT = "<artifactId>airness-parent-spring-boot</artifactId>";

    private static final String READY = """
        #!/bin/sh
        printf "%s\\n" ready
        """;

    @Test
    void theSpringParentSuppliesTheSameMandatoryScannerPolicy() {
        assertEquals(0, Run.SCANNERS.status(), Run.SCANNERS::toString);
    }

    /**
     * The scanner build of a consumer that inherits the Spring Boot parent, run once, when the test reaches it.
     */
    private static final class Run {

        private static final Consumer CONSUMER = Consumer.copy("scanner-spring-parent")
            .edit("pom.xml", pom -> pom.replaceFirst(JAVA_PARENT, SPRING_PARENT)).write("run.sh", READY);
        private static final Execution SCANNERS = CONSUMER.maven(
            "scanners_spring", "airness:shellcheck", "airness:checkov"
        );
    }
}
