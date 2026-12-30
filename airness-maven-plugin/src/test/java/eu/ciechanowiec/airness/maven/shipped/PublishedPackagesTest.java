package eu.ciechanowiec.airness.maven.shipped;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.maven.npm.CarriedPlace;
import eu.ciechanowiec.airness.maven.npm.ShippedPackage;
import java.util.List;
import java.util.Optional;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * The SBOM a module published says where each carried package lies and how its license was found.
 */
class PublishedPackagesTest {

    private static final String OG = "pkg:npm/og?carried_by=%40acme/kit%401.0.0&path=dist/%40vercel/og";
    private static final String PART = "pkg:npm/next@16.5.3#dist/satori";
    private static final String COMPONENT = """
        {"name": "sample", "purl": "%s", "licenses": [%s],
         "properties": [{"name": "airness:carried", "value": "%s"}]}""";

    @Test
    @SneakyThrows
    void readsWhereACarriedPackageLiesAndHowItsLicenseWasFound() {
        String concluded = COMPONENT.formatted(
            OG, "{\"license\": {\"id\": \"MPL-2.0\", \"acknowledgement\": \"concluded\"}}",
            "@acme/kit@1.0.0/dist/@vercel/og"
        );
        String stated = COMPONENT.formatted(PART, "{\"expression\": \"MPL-2.0\"}", "next@16.5.3/dist/satori");
        String ordinary = "{\"name\": \"ws\", \"version\": \"8.0.0\", \"purl\": \"pkg:npm/ws@8.0.0\"}";
        List<Optional<CarriedPlace>> places = PublishedPackages.of(
            new ObjectMapper().readTree("{\"components\": [" + String.join(", ", concluded, stated, ordinary) + "]}")
        ).stream().map(ShippedPackage::edges).map(ShippedPackage.Edges::carried).toList();
        CarriedPlace og = places.getFirst().orElseThrow();
        assertAll(
            () -> assertEquals(new CarriedPlace(OG, "@acme/kit@1.0.0", "dist/@vercel/og", true), og),
            () -> assertEquals("@acme/kit", og.carrierName()), () -> assertEquals("1.0.0", og.carrierVersion()),
            () -> assertEquals(
                new CarriedPlace(PART, "next@16.5.3", "dist/satori", false), places.get(1).orElseThrow()
            ),
            () -> assertTrue(places.getLast().isEmpty())
        );
    }
}
