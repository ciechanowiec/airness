package eu.ciechanowiec.airness.it.repository;

import static org.junit.jupiter.api.Assertions.assertTrue;

import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The assets archive this build installed carries the pinned software-project guideline and no other documentation
// tooling of this repository.
@Tag("repository")
@ResourceLock("repository")
class PublishedAssetsTest {

    private static final String GUIDELINE = "airness/files/generic/README-guideline-software-project.adoc.asset";
    private static final Pattern PINNED = Pattern.compile(
        "airness/files/generic/README-guideline-software-project[.]adoc[.]asset$"
    );
    private static final Pattern DOCUMENTATION = Pattern.compile(
        "(^|/)([.]vale|[.]docs|docinfo|README|githooks|lint-docs)"
    );

    @Test
    void thePublishedJarContainsOnlyThePinnedGuidelineDocumentation() {
        List<String> entries = Run.LISTING.lines();
        boolean pinned = entries.stream().anyMatch(entry -> entry.contains(GUIDELINE));
        boolean other = entries.stream().filter(entry -> !PINNED.matcher(entry).find())
            .anyMatch(entry -> DOCUMENTATION.matcher(entry).find());
        assertTrue(pinned && !other, "the published JAR content is not the pinned guideline-only shape");
    }

    /**
     * The listing of the installed assets archive, made once, when the test reaches it.
     */
    private static final class Run {

        private static final Path ASSETS = Harness.localRepository().resolve(
            "eu/ciechanowiec/airness-assets/" + Harness.version() + "/airness-assets-" + Harness.version() + ".jar"
        );
        private static final Execution LISTING = Execution.run(
            "published_assets_listing", Harness.scratch(), Map.of(), List.of("jar", "tf", ASSETS.toString())
        );
    }
}
