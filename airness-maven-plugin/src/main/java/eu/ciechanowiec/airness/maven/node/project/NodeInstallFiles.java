package eu.ciechanowiec.airness.maven.node.project;

import eu.ciechanowiec.airness.governance.Findings;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Keeps a module's node projects on pnpm's one lockfile, which pnpm checks against its registries, and on registries
 * named in one place and reached over https with a checked certificate.
 *
 * <p>pnpm reads only {@code pnpm-lock.yaml}. A lockfile of npm, Yarn or Bun beside it is never checked, yet a
 * dependency scanner, an update bot or a Dockerfile that runs {@code npm ci} reads it, and reports or installs
 * versions no gate judged. A project's {@code .npmrc} or {@code pnpm-workspace.yaml} that turns the certificate check
 * off, or an {@code .npmrc} that names a registry over plain http, lets anybody on the network path hand pnpm another
 * package the first time it resolves one. A registry on the loopback address never leaves the machine, as the one that
 * serves a harness SNAPSHOT does, so plain http is admitted there. The certificate check passes only when it reads
 * {@code true}, so no other spelling, such as {@code 0} or a value followed by an inline comment, passes for it.
 *
 * <p>pnpm refuses a lockfile entry whose tarball is not the one the registry publishes for that version, unless
 * {@code trustLockfile} tells it not to look or {@code pnprServer} names another server to do it. Then a trusted name
 * and version could install any other package, and so they could from a second lockfile, which no check reads. pnpm
 * also reads registries from {@code pnpm-workspace.yaml}, over those of {@code .npmrc}. The checks that need a
 * package's registry read {@code .npmrc} alone, so a registry named in the other file would install packages the checks
 * look up elsewhere.
 */
public final class NodeInstallFiles {

    static final String NPMRC = ".npmrc";

    private static final Set<String> WORKSPACE = Set.of(PnpmWorkspace.FILE);
    private static final Set<String> SETTINGS = Set.of(NPMRC, PnpmWorkspace.FILE);
    private static final Set<String> FOREIGN_LOCKFILES = Set.of(
        "package-lock.json", "npm-shrinkwrap.json", "yarn.lock", "bun.lock", "bun.lockb"
    );
    private static final Set<String> CERTIFICATE_CHECKS = Set.of("strict-ssl", "strictSsl");
    // The workspace settings that make pnpm install from another lockfile than the checks read, or keep it from
    // comparing that lockfile with the registry, each with what it does.
    private static final Map<String, String> UNCHECKED_LOCKFILES = Map.of(
        "trustLockfile", "lets the lockfile name any tarball for a package",
        "pnprServer", "lets the server it names check the lockfile in place of the registry",
        "gitBranchLockfile", "installs from a lockfile of the branch, which no check reads",
        "mergeGitBranchLockfiles", "installs from the lockfiles of every branch, which no check reads",
        "mergeGitBranchLockfilesBranchPattern", "installs from the lockfiles of every branch, which no check reads",
        "sharedWorkspaceLockfile", "lets a member install from a lockfile of its own, which no check reads",
        "lockfileDir", "installs from a lockfile in another directory, which no check reads"
    );
    private static final Set<String> WORKSPACE_REGISTRIES = Set.of(
        NpmRegistries.REGISTRY, "registries", "namedRegistries"
    );
    private static final Pattern PLAIN = Pattern.compile("(?i)http://.*");
    private static final Pattern LOOPBACK = Pattern.compile(
        "(?i)http://(localhost|127(\\.\\d{1,3}){3}|\\[::1])(:\\d+)?(/.*)?"
    );

    private final Path module;
    private final Collection<Path> files;

    /**
     * Records the files of one module.
     *
     * @param module the module directory
     * @param files  the module's files
     */
    public NodeInstallFiles(Path module, Collection<Path> files) {
        this.module = module;
        this.files = List.copyOf(files);
    }

    /**
     * The verdicts over the module's lockfiles and registry settings.
     *
     * @return one verdict per rule
     */
    public List<Findings> findings() {
        return List.of(
            new Findings("Keep pnpm-lock.yaml the only lockfile of a node project", this.lockfiles()),
            new Findings(
                "Reach every npm registry over https with its certificate checked", this.transport()
            ),
            new Findings(
                "Name every npm registry in .npmrc, where the checks of the harness read it",
                this.offences(WORKSPACE, NodeInstallFiles::misplaced)
            ),
            new Findings(
                "Install from the one pnpm-lock.yaml the checks read, compared with its registries by pnpm",
                this.offences(WORKSPACE, NodeInstallFiles::trusting)
            )
        );
    }

    private List<String> lockfiles() {
        return this.files.stream()
            .filter(file -> FOREIGN_LOCKFILES.contains(String.valueOf(file.getFileName())))
            .map(file -> this.named(file) + " is a lockfile pnpm never reads; remove it")
            .toList();
    }

    private List<String> transport() {
        return Stream.concat(
            this.offences(SETTINGS, NodeInstallFiles::unchecked).stream(),
            this.offences(Set.of(NPMRC), NodeInstallFiles::plain).stream()
        ).toList();
    }

    // What a judge finds in the settings of the module's files of the given names.
    private List<String> offences(Set<String> names, Function<Map.Entry<String, String>, Optional<String>> judge) {
        return this.files.stream().filter(file -> names.contains(String.valueOf(file.getFileName()))).flatMap(
            file -> settings(file).flatMap(setting -> judge.apply(setting).stream())
                .map(problem -> this.named(file) + ": " + problem)
        ).toList();
    }

    // The settings a file gives pnpm, as key and value: an .npmrc line by line, a workspace file by its mapping.
    private static Stream<Map.Entry<String, String>> settings(Path file) {
        return NPMRC.equals(String.valueOf(file.getFileName()))
            ? NpmrcLines.settings(file)
            : PnpmWorkspace.settings(file).entrySet().stream()
                .map(entry -> Map.entry(String.valueOf(entry.getKey()), String.valueOf(entry.getValue())));
    }

    private static Optional<String> unchecked(Map.Entry<String, String> setting) {
        return Optional.of(setting.getKey() + " " + setting.getValue() + " turns the registry's certificate check off")
            .filter(_ -> CERTIFICATE_CHECKS.contains(setting.getKey()) && !Boolean.parseBoolean(setting.getValue()));
    }

    private static Optional<String> plain(Map.Entry<String, String> setting) {
        String key = setting.getKey();
        String value = setting.getValue();
        boolean registry = NpmRegistries.REGISTRY.equals(key) || key.endsWith(":" + NpmRegistries.REGISTRY);
        return Optional.of(key + " " + value + " is reached over plain http")
            .filter(_ -> registry && PLAIN.matcher(value).matches() && !LOOPBACK.matcher(value).matches());
    }

    private static Optional<String> misplaced(Map.Entry<String, String> setting) {
        return Optional.of(
            setting.getKey() + " names registries in place of .npmrc; name each there, as registry=<url> or"
                + " @scope:registry=<url>"
        ).filter(_ -> WORKSPACE_REGISTRIES.contains(setting.getKey()));
    }

    // Refused whatever its value, since pnpm and this check could read one spelling of a truth value as two.
    private static Optional<String> trusting(Map.Entry<String, String> setting) {
        return Optional.ofNullable(UNCHECKED_LOCKFILES.get(setting.getKey()))
            .map(effect -> setting.getKey() + ' ' + effect + "; remove it");
    }

    private String named(Path file) {
        return this.module.relativize(file).toString().replace('\\', '/');
    }
}
