package eu.ciechanowiec.airness.maven.scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.governance.report.SuppressionDocument;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScannerResourcesTest {

    // Each Testcontainers module named after a database server, beside the product Dependency-Check guesses.
    private static final Map<String, String> SERVER_MODULES = Map.ofEntries(
        Map.entry("testcontainers-cassandra", "cpe:/a:apache:cassandra:5.0.6"),
        Map.entry("testcontainers-clickhouse", "cpe:/a:clickhouse:clickhouse:25.8.1"),
        Map.entry("testcontainers-cockroachdb", "cpe:/a:cockroachlabs:cockroachdb:25.3.2"),
        Map.entry("testcontainers-couchbase", "cpe:/a:couchbase:couchbase_server:7.6.7"),
        Map.entry("testcontainers-db2", "cpe:/a:ibm:db2:11.5.9"),
        Map.entry("testcontainers-influxdb", "cpe:/a:influxdata:influxdb:2.7.12"),
        Map.entry("testcontainers-mariadb", "cpe:/a:mariadb:mariadb:2.0.2"),
        Map.entry("testcontainers-mongodb", "cpe:/a:mongodb:mongodb:8.0.15"),
        Map.entry("testcontainers-mssqlserver", "cpe:/a:microsoft:sql_server:2022"),
        Map.entry("testcontainers-mysql", "cpe:/a:oracle:mysql:2.0.2"),
        Map.entry("testcontainers-neo4j", "cpe:/a:neo4j:neo4j:5.26.14"),
        Map.entry("testcontainers-oracle-free", "cpe:/a:oracle:database_server:23.9"),
        Map.entry("testcontainers-oracle-xe", "cpe:/a:oracle:database_server:21.3.0"),
        Map.entry("testcontainers-postgresql", "cpe:/a:postgresql:postgresql:2.0.2"),
        Map.entry("mysql", "cpe:/a:mysql:mysql:1.21.3")
    );

    @Test
    @SneakyThrows
    void bundlesDatedExceptionsForNamedAdvisories(@TempDir Path directory) {
        Path eclipse = ScannerResources.copy("eclipse-suppressions.xml", directory);
        assertTrue(new SuppressionDocument(eclipse).problems(LocalDate.now(ZoneOffset.UTC)).isEmpty());
        Path tools = ScannerResources.copy("tool-suppressions.xml", directory);
        assertTrue(new SuppressionDocument(tools).problems(LocalDate.now(ZoneOffset.UTC)).isEmpty());
        Path self = ScannerResources.copy("self-tool-suppressions.xml", directory);
        assertTrue(new SuppressionDocument(self).problems(LocalDate.now(ZoneOffset.UTC)).isEmpty());
        Path spring = ScannerResources.copy("spring-tool-suppressions.xml", directory);
        assertTrue(new SuppressionDocument(spring).problems(LocalDate.now(ZoneOffset.UTC)).isEmpty());
    }

    @Test
    @SneakyThrows
    void readsProducerResourcesAndRefusesMissingOnes(@TempDir Path directory) {
        Path policy = ScannerResources.copy("checkov-policy.tsv", directory);
        assertTrue(Files.readString(policy).contains("CKV_DOCKER_2"));
        assertThrows(IOException.class, () -> ScannerResources.copy("not-a-resource", directory));
    }

    @Test
    @SneakyThrows
    void keepsOnlyTheToolSuppressionsAModuleResolves(@TempDir Path directory) {
        String checkstyle = "pkg:maven/org.apache.maven.plugins/maven-checkstyle-plugin@3.6.0?type=jar";
        Path generic = Files.createDirectories(directory.resolve("generic"));
        Path written = ScannerResources.copyApplicable(
            generic, List.of("pkg:maven/eu.ciechanowiec/airness-maven-plugin@1?type=jar")
        );
        String none = Files.readString(written);
        assertFalse(none.contains("<suppress>"), "a module on airness-parent resolves neither wrapper: " + none);
        assertTrue(new SuppressionDocument(written).problems(LocalDate.now(ZoneOffset.UTC)).isEmpty());
        Path partial = Files.createDirectories(directory.resolve("partial"));
        String checkstyleOnly = Files.readString(
            ScannerResources.copyApplicable(partial, List.of(checkstyle))
        );
        assertTrue(checkstyleOnly.contains("maven-checkstyle-plugin"));
        assertFalse(checkstyleOnly.contains("maven-pmd-plugin"));
        String pmd = "pkg:maven/org.apache.maven.plugins/maven-pmd-plugin@3.28.0?type=jar";
        Path java = Files.createDirectories(directory.resolve("java"));
        Path shipped = ScannerResources.copy("tool-suppressions.xml", Files.createDirectories(directory.resolve("x")));
        assertEquals(
            Files.readString(shipped),
            Files.readString(ScannerResources.copyApplicable(java, List.of(checkstyle, pmd))),
            "a Java module that resolves both wrappers keeps the file as shipped"
        );
    }

    @Test
    @SneakyThrows
    void dropsOnlyTheServerIdentityOfTestcontainersModulesNamedAfterOne(@TempDir Path directory) {
        String document = Files.readString(ScannerResources.copy("testcontainers-suppressions.xml", directory));
        assertTrue(document.contains("<suppress base=\"true\">"), "a project without these modules uses none");
        Pattern modules = Pattern.compile(element(document, "packageUrl"));
        Pattern products = Pattern.compile(element(document, "cpe"));
        SERVER_MODULES.forEach(
            (artifact, product) -> {
                assertTrue(modules.matcher("pkg:maven/org.testcontainers/" + artifact + "@2.0.2?type=jar").matches());
                assertTrue(products.matcher(product).matches(), product);
            }
        );
        List<String> scanned = List.of(
            "pkg:maven/org.testcontainers/testcontainers@2.0.2?type=jar",
            "pkg:maven/org.testcontainers/testcontainers-junit-jupiter@2.0.2?type=jar",
            "pkg:maven/org.testcontainers/testcontainers-jdbc@2.0.2?type=jar",
            "pkg:maven/org.mariadb.jdbc/mariadb-java-client@3.5.6?type=jar",
            "pkg:maven/org.postgresql/postgresql@42.7.8?type=jar"
        );
        assertTrue(scanned.stream().noneMatch(address -> modules.matcher(address).matches()), "drivers stay scanned");
        assertFalse(products.matcher("cpe:/a:testcontainers:testcontainers:2.0.2").matches());
        assertFalse(products.matcher("cpe:/a:apache:commons_compress:1.28.0").matches());
    }

    private static String element(String document, String name) {
        Matcher element = Pattern.compile("<" + name + " regex=\"true\">([^<]+)</" + name + ">").matcher(document);
        assertTrue(element.find(), name);
        return element.group(1);
    }
}
