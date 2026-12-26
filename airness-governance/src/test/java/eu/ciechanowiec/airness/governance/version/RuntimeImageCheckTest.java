package eu.ciechanowiec.airness.governance.version;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A Dockerfile runs the Node.js the toolchain pins or a newer release of its major version, and the major version of
 * Java the toolchain pins.
 */
class RuntimeImageCheckTest {

    private static final String PLACE = "Dockerfile:1";

    private static List<String> offences(String reference) {
        return new RuntimeImageCheck(List.of(new NamedImage(reference, PLACE)), "26.15.1", "25.0.5.1+2")
            .findings().getFirst().offences();
    }

    @Test
    void passesTheRuntimeTheBuildTestsWith() {
        assertEquals(
            List.of(),
            Stream.of(
                "node:26.15.1-alpine", "node:26.15.1", "node:26.16.0-slim", "docker.io/library/node:26.15.1-alpine",
                "public.ecr.aws/docker/library/node:26.15.1", "gcr.io/distroless/nodejs26-debian13:nonroot",
                "eclipse-temurin:25-jre-alpine", "eclipse-temurin:25.0.4_7-jdk", "amazoncorretto:25",
                "azul/zulu-openjdk-alpine:25-jre", "bellsoft/liberica-openjre-alpine:25",
                "ibm-semeru-runtimes:open-25-jre",
                "gcr.io/distroless/java25-debian13", "maven:3.9.11-eclipse-temurin-25-alpine",
                "gcr.io/distroless/java-base", "maven:3.9.11", "alpine:3.24", "node:${NODE}-alpine", "example/node:20"
            ).filter(written -> !offences(written).equals(List.of())).toList(),
            "each of these is read otherwise"
        );
    }

    @Test
    void namesTheNodeImageThatRunsWhatIsTested() {
        Map<String, String> repairs = Map.of(
            "node:26.13.1-alpine", "node:26.15.1-alpine", "node:26-alpine", "node:26.15.1",
            "node:24.11.0-slim", "node:26.15.1-slim", "node:27.0.0", "node:26.15.1", "node:lts", "node:26.15.1"
        );
        repairs.forEach(
            (reference, repair) -> assertEquals(
                List.of(PLACE + ": " + reference + "; name " + repair + ", or a newer release of Node.js 26"),
                offences(reference)
            )
        );
    }

    @Test
    void refusesAnotherMajorVersionOfJava() {
        assertEquals(
            List.of(),
            Stream.of(
                "eclipse-temurin:21-jre-alpine", "amazoncorretto:21", "sapmachine:21", "azul/zulu-openjdk:21",
                "bellsoft/liberica-openjdk-debian:21", "ibm-semeru-runtimes:open-21-jre",
                "gcr.io/distroless/java21-debian13:nonroot", "maven:3.9.11-eclipse-temurin-21",
                "maven:3.9.11-amazoncorretto-21", "openjdk:21-slim",
                "public.ecr.aws/amazoncorretto/amazoncorretto:21", "mcr.microsoft.com/openjdk/jdk:21-ubuntu",
                "public.ecr.aws/lambda/java:21", "amazon/aws-lambda-java:21", "ghcr.io/graalvm/jdk-community:21"
            ).filter(
                written -> !offences(written).equals(
                    List.of(PLACE + ": " + written + " runs Java 21; run Java 25")
                )
            ).toList(),
            "each of these is read otherwise"
        );
    }

    @Test
    void refusesAnotherMajorVersionOfNodeInADistrolessImage() {
        assertEquals(
            List.of(PLACE + ": gcr.io/distroless/nodejs24-debian13 runs Node.js 24; run Node.js 26"),
            offences("gcr.io/distroless/nodejs24-debian13")
        );
    }
}
