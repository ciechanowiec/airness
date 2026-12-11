package eu.ciechanowiec.airness.governance.blocklist;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Located;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The reader finds the images a services wrapper starts, however the wrapper writes the reference: quoted in any
 * of the three ways, held in a constant of the same source, or imported by name from a module beside it, and
 * nothing that merely looks like one.
 */
class NodeImageLiteralsTest {

    private static final String IMPORT = "import { withServices } from '@airness/node/services'\n";

    private static List<String> in(String source) {
        return in(source, Map.of());
    }

    private static List<String> in(String source, Map<String, String> modules) {
        return NodeImageLiterals.in(source, specifier -> Optional.ofNullable(modules.get(specifier))).stream()
            .map(Located::value)
            .toList();
    }

    @Test
    void readsAnImageQuotedInEachWay() {
        String source = IMPORT + """
            await withServices({
              containers: [
                { key: 'db', image: 'postgres:18.1-alpine', ports: ['5432/tcp'] },
                { key: 'objects', image: "rustfs/rustfs:1.0.7" },
                { key: 'mail', image: `axllent/mailpit:v1.34.1` },
              ],
            })
            """;
        assertEquals(List.of("postgres:18.1-alpine", "rustfs/rustfs:1.0.7", "axllent/mailpit:v1.34.1"), in(source));
        assertEquals(
            List.of(4, 5, 6),
            NodeImageLiterals.in(source, _ -> Optional.empty()).stream().map(Located::line).toList()
        );
    }

    @Test
    void followsAConstantOfTheSameSource() {
        String source = IMPORT + """
            const DATABASE_IMAGE: string = 'postgres:18.1-alpine'
            const MAIL_IMAGE = "axllent/mailpit:v1.34.1";
            await withServices({ containers: [{ image: DATABASE_IMAGE }, { image: MAIL_IMAGE, key: 'mail' }] })
            """;
        assertEquals(List.of("postgres:18.1-alpine", "axllent/mailpit:v1.34.1"), in(source));
    }

    @Test
    void followsAConstantImportedByNameFromAModuleBesideIt() {
        String source = IMPORT + """
            import { CLIENT_ID, KEYCLOAK_IMAGE as IDENTITY } from './keycloak'
            await withServices({ containers: [{ key: 'keycloak', image: IDENTITY, ports: ['8080/tcp'] }] })
            """;
        String keycloak = """
            // The image every Keycloak of the project starts, pinned.
            export const KEYCLOAK_IMAGE: string = 'quay.io/keycloak/keycloak:26.8.2'
            export const CLIENT_ID: string = 'web'
            """;
        assertEquals(List.of("quay.io/keycloak/keycloak:26.8.2"), in(source, Map.of("./keycloak", keycloak)));
        assertEquals(List.of(), in(source), "a module that cannot be read names nothing");
    }

    @Test
    void readsTheImageOfAOneOffContainerOnlyWhereItCarriesATagOrADigest() {
        String digest = "sha256:" + "a".repeat(64);
        String source = IMPORT + """
            const BUCKET_TOOL = 'rustfs/rc:1.0.7'
            await withServices({
              containers: [],
              prepare: (services) => {
                services.once('rustfs/rustfs:1.0.7', ['bucket', 'create'])
                services.once("alpine@%s", ['true'])
                services.once(BUCKET_TOOL, [])
                server.once('error', reject)
              },
            })
            """.formatted(digest);
        assertEquals(
            List.of("rustfs/rustfs:1.0.7", "alpine@" + digest, "rustfs/rc:1.0.7"), in(source)
        );
    }

    @Test
    void readsNothingInASourceThatDoesNotImportTheServicesHelper() {
        String source = """
            export const hero = { image: 'hero.png', alt: 'A hero' }
            export const card = { image: 'postgres:18.1' }
            """;
        assertEquals(List.of(), in(source), "an image key elsewhere is as often a picture as a container");
    }

    @Test
    void ignoresACommentAPlaceholderAndAConcatenation() {
        String source = IMPORT + """
            const VERSION = '18.1'
            // { image: 'postgres:17.0' },
            /* { image: 'redis:7.2.5' }, */
            await withServices({
              containers: [
                { image: `postgres:${VERSION}` },
                { image: 'postgres:' + VERSION },
                { image: imageFor('db') },
                { image: UNKNOWN },
                { image: 'a sentence, not an image' },
              ],
            })
            """;
        assertEquals(List.of(), in(source), "a reader with no compiler reads only what is written out");
    }

    @Test
    void keepsAQuotedDoubleSlashFromOpeningAComment() {
        String source = IMPORT + """
            const ORIGIN = 'http://127.0.0.1:18080'
            await withServices({ containers: [{ key: 'db', image: 'postgres:18.1' }] })
            """;
        assertEquals(List.of("postgres:18.1"), in(source));
    }
}
