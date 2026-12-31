package eu.ciechanowiec.airness.governance.asset;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.Repository;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The version of a tool the toolchain manifest pins stands in no file the harness does not write.
 *
 * <p>A version manager, an editor and a CI step each read the version of a tool from a file of their own, so one
 * version ends up in several files, and nothing moves them together. The harness writes the files most tools read
 * from the manifest, once each at the repository root, and holds them to it as managed files. This check closes
 * what is left: a further copy of such a file in another directory, a file only another version manager reads, a
 * line of the project's own that lists a pinned tool again in {@code .tool-versions}, and an opt-out that would
 * hand one of the managed files to the project.
 */
public final class VersionFileCheck {

    private static final String TOOL_VERSIONS = ".tool-versions";
    private static final String KEPT = "keep the one Airness writes at the repository root";
    private static final Map<String, String> REPAIRS = Map.of(
        TOOL_VERSIONS, KEPT,
        ".java-version", KEPT,
        ".nvmrc", KEPT,
        ".opentofu-version", KEPT,
        ".node-version", "fnm reads the .nvmrc Airness writes",
        ".terraform-version", "Airness bans Terraform, and OpenTofu is named by the .opentofu-version it writes",
        ".sdkmanrc", "the .tool-versions and .java-version Airness writes name Maven and Java"
    );
    private static final Pattern MISE = Pattern.compile(
        "(?:^|.*/)(?:\\.?mise(?:\\.[^/]+)?|\\.?mise/(?:config(?:\\.[^/]+)?|conf\\.d/[^/]+))\\.toml"
    );
    private static final String MISE_REPAIR = "mise reads the .tool-versions Airness writes";
    // The names the version managers know each pinned tool by. mise may write a backend ahead of the name.
    private static final Set<String> PINNED = Set.of(
        "java", "jq", "maven", "node", "nodejs", "pnpm", "opentofu", "tofu"
    );
    private static final Pattern BACKEND = Pattern.compile("^.*[:/]");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final String COMMENT = "#";

    private final Path root;
    private final Set<String> unmanaged;
    private final Set<String> placed;

    /**
     * Reads nothing yet, holding only where to look and which files the harness places.
     *
     * @param root      the working tree root
     * @param catalogue the files the harness owns
     * @param unmanaged repository-relative paths this project has taken over
     * @param sites     the directories that receive files, with the layers present in each
     */
    public VersionFileCheck(
        Path root, AssetCatalogue catalogue, Collection<String> unmanaged, Collection<AssetSite> sites
    ) {
        this.root = root;
        this.unmanaged = Set.copyOf(unmanaged);
        AssetPlan plan = new AssetPlan(catalogue, sites);
        this.placed = Stream.concat(
            plan.placements(AssetPolicy.PINNED).map(AssetPlan.Placement::file), plan.sections().keySet().stream()
        ).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * The ways a version can stand outside what the toolchain manifest decides.
     *
     * @return one verdict per rule
     */
    public List<Findings> findings() {
        return List.of(
            new Findings("Version files beside the ones Airness writes, so delete these", this.copies()),
            new Findings("Tools Airness pins that this project lists again, so delete these lines", this.repeated()),
            new Findings("Version files this project may not take over, so delete these opt-outs", this.taken())
        );
    }

    private List<String> copies() {
        return Repository.trackedFiles(this.root).stream()
            .map(file -> this.root.relativize(file).toString().replace('\\', '/'))
            .filter(file -> !this.placed.contains(file))
            .flatMap(file -> repair(file).map(repair -> file + " (" + repair + ')').stream())
            .sorted()
            .toList();
    }

    private static Optional<String> repair(String file) {
        String name = file.substring(file.lastIndexOf('/') + 1);
        return Optional.ofNullable(REPAIRS.get(name))
            .or(() -> Optional.of(MISE_REPAIR).filter(_ -> MISE.matcher(file).matches()));
    }

    private List<String> repeated() {
        String content = Repository.readText(this.root.resolve(TOOL_VERSIONS)).orElse("");
        BitSet managed = ManagedSections.managedLines(content);
        List<String> lines = content.lines().toList();
        return IntStream.range(0, lines.size())
            .filter(index -> !managed.get(index))
            .boxed()
            .flatMap(index -> repeated(index + 1, lines.get(index)).stream())
            .toList();
    }

    private static Optional<String> repeated(int number, String line) {
        String tool = SPACE.split(line.split(COMMENT, 2)[0].strip(), 2)[0];
        return Optional.of(BACKEND.matcher(tool).replaceFirst(""))
            .filter(PINNED::contains)
            .map(_ -> TOOL_VERSIONS + ':' + number + ' ' + tool + " (the Airness toolchain decides its version)");
    }

    private List<String> taken() {
        return this.unmanaged.stream().filter(this.placed::contains).filter(REPAIRS::containsKey).sorted().toList();
    }
}
