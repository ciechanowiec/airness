package eu.ciechanowiec.airness.governance.version;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * One image is named in one version however it is spelled, while its variants may differ.
 */
class ImageAgreementCheckTest {

    private static final String POSTGRES = "postgres:18";
    private static final String ONE = "@sha256:" + "a".repeat(64);
    private static final String OTHER = "@sha256:" + "b".repeat(64);

    // The offences over references named in one file after another.
    private static List<String> offences(String... references) {
        return new ImageAgreementCheck(
            IntStream.range(0, references.length)
                .mapToObj(index -> new NamedImage(references[index], "file" + index + ":1")).toList()
        ).findings().getFirst().offences();
    }

    @Test
    void namesEveryVersionAndEveryPlace() {
        assertEquals(
            List.of("postgres differs: 18-alpine in file0:1 and file2:1, 17-alpine in file1:1"),
            offences("postgres:18-alpine", "docker.io/library/postgres:17-alpine", "postgres:18-alpine", "alpine:3.24")
        );
    }

    @Test
    void comparesAVersionAsItIsWritten() {
        assertEquals(List.of("postgres differs: 18 in file0:1, 18.4 in file1:1"), offences(POSTGRES, "postgres:18.4"));
    }

    @Test
    void letsVariantsOfOneVersionDiffer() {
        assertEquals(
            List.of(),
            offences(
                "eclipse-temurin:25-jdk", "eclipse-temurin:25-jre-alpine" + ONE, "eclipse-temurin:25-jre-alpine" + ONE,
                "example/app:v1.2.0", "example/app:1.2.0", "debian:trixie", "debian:trixie-slim"
            )
        );
    }

    @Test
    void holdsOneTagToOneDigest() {
        assertEquals(
            List.of(
                "node differs: 26.15.1 with sha256:" + "a".repeat(64) + " in file0:1, 26.15.1 with sha256:"
                    + "b".repeat(64) + " in file1:1",
                "postgres differs: 18 with no digest in file2:1, 18 with sha256:" + "a".repeat(64) + " in file3:1"
            ),
            offences("node:26.15.1" + ONE, "node:26.15.1" + OTHER, POSTGRES, POSTGRES + ONE)
        );
    }

    @Test
    void readsTheMirrorOfAwsAsTheImageItMirrors() {
        String mirror = "public.ecr.aws/docker/library/";
        assertEquals(
            List.of("postgres differs: 19 in file0:1, 18 in file1:1"), offences("postgres:19", mirror + POSTGRES)
        );
        assertEquals(
            List.of(), offences(POSTGRES + ONE, mirror + POSTGRES + OTHER), "a mirror packs its own digest"
        );
    }

    @Test
    void passesOverAReferenceAVariableDecides() {
        ImageAgreementCheck check = new ImageAgreementCheck(
            List.of(new NamedImage("postgres:${TAG}", "a:1"), new NamedImage(POSTGRES, "b:1"))
        );
        assertEquals(1, check.scanned());
        assertEquals(List.of(), check.findings().getFirst().offences());
    }
}
