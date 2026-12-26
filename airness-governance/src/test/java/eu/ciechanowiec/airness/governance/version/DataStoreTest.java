package eu.ciechanowiec.airness.governance.version;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A product is recognised under every name its image is pulled by, and its major version is read from a tag as from a
 * version.
 */
class DataStoreTest {

    private static final String PLACE = "compose.yaml:3";

    @Test
    void recognisesTheImagesOfAProduct() {
        Map<String, DataStore> products = Map.of(
            "postgres:18-alpine", DataStore.POSTGRESQL,
            "docker.io/library/postgres:18", DataStore.POSTGRESQL,
            "public.ecr.aws/docker/library/postgres:18", DataStore.POSTGRESQL,
            "pgvector/pgvector:pg18", DataStore.POSTGRESQL, "postgis/postgis:18-3.6", DataStore.POSTGRESQL,
            "valkey/valkey:9.0", DataStore.VALKEY, "public.ecr.aws/valkey/valkey:9.0", DataStore.VALKEY,
            "mysql:8.4", DataStore.MYSQL, "mariadb:11.8", DataStore.MARIADB,
            "redis:7.2", DataStore.REDIS
        );
        products.forEach(
            (reference, product) -> assertEquals(
                Optional.of(product), DataStore.of(new NamedImage(reference, PLACE)), reference
            )
        );
    }

    @Test
    void knowsNoProductBehindAnotherImage() {
        assertEquals(Optional.empty(), DataStore.of(new NamedImage("example/postgres-exporter:1", PLACE)));
    }

    @Test
    void readsTheMajorVersion() {
        assertAll(
            () -> assertEquals(Optional.of("18"), DataStore.POSTGRESQL.major("18.4-alpine")),
            () -> assertEquals(
                Optional.of("18"),
                DataStore.POSTGRESQL.version(new NamedImage("pgvector/pgvector:0.8.1-pg18-trixie", PLACE))
            ),
            () -> assertEquals(
                Optional.empty(), DataStore.POSTGRESQL.version(new NamedImage("pgvector/pgvector:0.8.1", PLACE))
            ),
            () -> assertEquals(Optional.of("8.4"), DataStore.MYSQL.major("8.4.9")),
            () -> assertEquals(Optional.empty(), DataStore.VALKEY.major("latest")),
            () -> assertTrue(DataStore.POSTGRESQL.minor("18.4")),
            () -> assertFalse(DataStore.POSTGRESQL.minor("18")),
            () -> assertFalse(DataStore.MYSQL.minor("8.4"))
        );
    }

    @Test
    void agreesOnTheMajorVersionAlone() {
        assertAll(
            () -> assertTrue(DataStore.POSTGRESQL.agree("18-alpine", "18.4")),
            () -> assertFalse(DataStore.POSTGRESQL.agree("18", "17.4")),
            () -> assertFalse(DataStore.POSTGRESQL.agree("1", "18"), "1 is no prefix of the number 18"),
            () -> assertTrue(DataStore.MYSQL.agree("8", "8.4.9"), "8 leaves the series open"),
            () -> assertFalse(DataStore.MYSQL.agree("8.0", "8.4"))
        );
    }

    @Test
    void namesTheMinimumOnlyBelowIt() {
        List<NamedImage> images = List.of(
            new NamedImage("postgres:17-alpine", PLACE), new NamedImage("postgres:17-alpine", PLACE),
            new NamedImage("valkey/valkey:8.1.4", "cache.sh:2"), new NamedImage("postgres:18", PLACE),
            new NamedImage("valkey/valkey:10.0", PLACE), new NamedImage("postgres:bookworm", PLACE),
            new NamedImage("pgvector/pgvector:1.0.0-pg18", PLACE), new NamedImage(
                "pgvector/pgvector:0.8.1-pg17", "db.sh:9"
            ),
            new NamedImage("mysql:5.7", PLACE), new NamedImage("alpine:3.24", PLACE)
        );
        assertEquals(
            List.of(
                "compose.yaml:3: postgres:17-alpine; run PostgreSQL 18 or later",
                "cache.sh:2: valkey/valkey:8.1.4; run Valkey 9 or later",
                "db.sh:9: pgvector/pgvector:0.8.1-pg17; run PostgreSQL 18 or later"
            ),
            new ImageMinimumCheck(images).findings().getFirst().offences()
        );
    }
}
