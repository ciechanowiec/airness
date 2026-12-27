package eu.ciechanowiec.airness.governance.action;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A release is a tag that ends in a stable version no longer tag refines, compared by version within its series.
 */
class ActionReleasesTest {

    private static ActionReleases tagged(String... tags) {
        return ActionReleases.of(
            Stream.of(tags).collect(Collectors.toMap(Function.identity(), tag -> "commit of " + tag))
        );
    }

    // The release each tag points to, by a commit of its own unless another is named after an equals sign.
    private static ActionReleases pointing(String... tags) {
        return ActionReleases.of(
            Stream.of(tags).map(tag -> tag.split("=", 2)).collect(Collectors.toMap(tag -> tag[0], tag -> tag[1]))
        );
    }

    private static List<String> names(List<ActionRelease> releases) {
        return releases.stream().map(ActionRelease::tag).toList();
    }

    private static List<String> after(ActionReleases releases, String tag) {
        return names(releases.after(releases.named(tag).orElseThrow()));
    }

    @Test
    void ordersReleasesByVersionRatherThanByText() {
        assertEquals(
            List.of("v2.0.0", "v9.0.0", "v10.0.0", "v10.0.10"),
            names(tagged("v10.0.10", "v9.0.0", "v10.0.0", "v2.0.0").listed())
        );
    }

    @Test
    void leavesOutATagItsPublisherMovesFromReleaseToRelease() {
        assertEquals(
            List.of("v6.0.0", "v6.1.0", "v60.0.0"),
            names(pointing("v6=new", "v6.1=new", "v6.1.0=new", "v6.0.0=old", "v60.0.0=new").listed())
        );
    }

    @Test
    void keepsAReleaseALaterOneRefinesOnAnotherCommit() {
        assertEquals(List.of("v1.2.4", "v1.2.4.1"), names(tagged("v1.2.4", "v1.2.4.1").listed()));
    }

    @Test
    void keepsReleasesNumberedByOneNumberAlone() {
        assertEquals(List.of("v15", "v16"), names(tagged("v16", "v15").listed()));
    }

    @Test
    void leavesOutPrereleasesAndNames() {
        assertEquals(
            List.of("1.0.0"),
            names(
                tagged(
                    "1.0.0", "v6-beta", "v2.0.0-rc.1", "v2.0.0-rc-1", "v2-rc-1", "2.0.0-beta1", "v3.2.2-node20",
                    "setup/v2.0.0-rc-1", "main", "latest", "r12"
                ).listed()
            )
        );
    }

    @Test
    void leavesOutATagThatIsUnsafeToPaste() {
        assertEquals(
            List.of("@scope/pkg@1.2.3"),
            names(tagged("@scope/pkg@1.2.3", "x$(id)/v1.0", "a b/v1.0", "a;b-v1.0", "x\u202E/v1.0").listed())
        );
    }

    @Test
    void comparesOnlyReleasesOfOneSeries() {
        ActionReleases releases = tagged("setup/v1.0.0", "setup/v1.1.0", "deploy-v3.0.0", "v2.0.0");
        assertAll(
            () -> assertEquals(List.of("setup/v1.1.0"), after(releases, "setup/v1.0.0")),
            () -> assertEquals(List.of(), after(releases, "deploy-v3.0.0")),
            () -> assertEquals(List.of(), after(releases, "v2.0.0"))
        );
    }

    @Test
    void listsLaterVersionsTheNewestFirst() {
        ActionReleases releases = tagged("v5.0.5", "v5.1.0", "v6.0.0", "v6.1.0");
        assertAll(
            () -> assertEquals(List.of("v6.1.0", "v6.0.0", "v5.1.0"), after(releases, "v5.0.5")),
            () -> assertEquals(List.of(), after(releases, "v6.1.0"))
        );
    }

    @Test
    void readsOneVersionTaggedTwiceAsOneVersion() {
        ActionReleases releases = tagged("6.2.2", "v6.2.2");
        assertAll(
            () -> assertEquals(List.of(), after(releases, "6.2.2")),
            () -> assertEquals(List.of(), after(releases, "v6.2.2"))
        );
    }

    @Test
    void namesTheNewestReleaseOfACommit() {
        ActionReleases releases = pointing("v1.0.0=same", "v1.0.1=same", "v1.0.2=other");
        assertAll(
            () -> assertEquals("v1.0.1", releases.at("same", "").orElseThrow().tag()),
            () -> assertEquals(List.of(), releases.at("none", "").stream().toList())
        );
    }

    @Test
    void namesTheReleaseOfTheAskedSeriesBeforeAnyOther() {
        ActionReleases releases = pointing(
            "v1.29.5=same", "typos-v0.10.34=same", "core-v5.0.2=same", "core-v6.0.0=own"
        );
        assertAll(
            () -> assertEquals("v1.29.5", releases.at("same", "").orElseThrow().tag()),
            () -> assertEquals("typos-v0.10.34", releases.at("same", "typos-").orElseThrow().tag()),
            () -> assertEquals("core-v6.0.0", releases.at("own", "").orElseThrow().tag())
        );
    }
}
