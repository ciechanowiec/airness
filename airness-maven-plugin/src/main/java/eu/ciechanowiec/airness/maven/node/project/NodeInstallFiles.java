package eu.ciechanowiec.airness.maven.node.project;

import eu.ciechanowiec.airness.governance.Findings;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Keeps a module's node projects on pnpm's one lockfile, which pnpm checks against its registries, and on registries
 * named in one place and reached over https with a checked certificate.
 *
 * <p>pnpm reads only {@code pnpm-lock.yaml}. A lockfile of npm, Yarn or Bun beside it is never checked, yet a
 * dependency scanner, an update bot or a Dockerfile that runs {@code npm ci} reads it, and reports or installs
 * versions no gate judged. What a project's {@code .npmrc} may hold is stated by {@link ProjectNpmrc}. A
 * {@code pnpm-workspace.yaml} that turns the certificate check off lets anybody on the network path hand pnpm another
 * package the first time it resolves one. The check passes only when it reads {@code true}, so no other spelling, such
 * as {@code 0}, passes for it.
 *
 * <p>pnpm refuses a lockfile entry whose tarball is not the one the registry publishes for that version, unless
 * {@code trustLockfile} tells it not to look or {@code pnprServer} names another server to do it. Then a trusted name
 * and version could install any other package, and so they could from a second lockfile, which no check reads. pnpm
 * also reads registries from {@code pnpm-workspace.yaml}, over those of {@code .npmrc}. The checks that need a
 * package's registry read {@code .npmrc} alone, so a registry named in the other file would install packages the checks
 * look up elsewhere.
 */
public final class NodeInstallFiles {

    /**
     * The name of the file that configures pnpm for a project.
     */
    public static final String NPMRC = ".npmrc";

    private static final List<String> PNPM_FILES = List.of(
        NPMRC, PnpmWorkspace.FILE, NodeManifests.MANIFEST, PnpmLock.NAME
    );
    private static final Set<String> FOREIGN_LOCKFILES = Set.of(
        "package-lock.json", "npm-shrinkwrap.json", "yarn.lock", "bun.lock", "bun.lockb"
    );
    private static final Set<String> CERTIFICATE_CHECKS = Set.of("strict-ssl", "strictSsl");
    private static final Set<String> PROXIES = Set.of("httpProxy", "httpsProxy", "proxy", "noProxy", "noproxy");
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
            new Findings("Spell the name of every file pnpm reads as pnpm does", this.misspelled()),
            new Findings(
                "Name only registries, reached over https, in the .npmrc of a project", this.npmrcs()
            ),
            new Findings(
                "Keep the certificate check of every npm registry on", this.workspaces(NodeInstallFiles::unchecked)
            ),
            new Findings(
                "Leave the proxy to the machine an install runs on", this.workspaces(NodeInstallFiles::proxied)
            ),
            new Findings(
                "Name every npm registry in .npmrc, where the checks of the harness read it",
                this.workspaces(NodeInstallFiles::misplaced)
            ),
            new Findings(
                "Install from the one pnpm-lock.yaml the checks read, compared with its registries by pnpm",
                this.workspaces(NodeInstallFiles::trusting)
            )
        );
    }

    private List<String> lockfiles() {
        return this.files.stream()
            .filter(file -> FOREIGN_LOCKFILES.contains(String.valueOf(file.getFileName())))
            .map(file -> this.relative(file) + " is a lockfile pnpm never reads; remove it")
            .toList();
    }

    private List<String> npmrcs() {
        return this.named(NPMRC).flatMap(
            file -> ProjectNpmrc.problems(file).stream().map(problem -> this.relative(file) + ": " + problem)
        ).toList();
    }

    // What a judge finds in the settings of the module's workspace files.
    private List<String> workspaces(Function<Map.Entry<String, String>, Optional<String>> judge) {
        return this.named(PnpmWorkspace.FILE).flatMap(
            file -> PnpmWorkspace.settings(file).entrySet().stream()
                .map(entry -> Map.entry(String.valueOf(entry.getKey()), String.valueOf(entry.getValue())))
                .flatMap(setting -> judge.apply(setting).stream())
                .map(problem -> this.relative(file) + ": " + problem)
        ).toList();
    }

    // macOS and Windows open a file under any letter case of its name, so pnpm there reads one the checks pass over.
    private List<String> misspelled() {
        return PNPM_FILES.stream().flatMap(
            name -> this.files.stream().filter(file -> name.equalsIgnoreCase(String.valueOf(file.getFileName())))
                .filter(file -> !name.equals(String.valueOf(file.getFileName())))
                .map(file -> this.relative(file) + " is opened as " + name + " on some systems; rename it to that")
        ).toList();
    }

    private Stream<Path> named(String name) {
        return this.files.stream().filter(file -> name.equals(String.valueOf(file.getFileName())));
    }

    private static Optional<String> unchecked(Map.Entry<String, String> setting) {
        return Optional.of(setting.getKey() + " " + setting.getValue() + " turns the registry's certificate check off")
            .filter(_ -> CERTIFICATE_CHECKS.contains(setting.getKey()) && !Boolean.parseBoolean(setting.getValue()));
    }

    // A registry on this machine answers over http, so a proxy could answer in its place without any certificate.
    private static Optional<String> proxied(Map.Entry<String, String> setting) {
        return Optional.of(
            setting.getKey()
                + " routes the requests to a registry through a proxy; name it in the user's .npmrc instead"
        ).filter(_ -> PROXIES.contains(setting.getKey()));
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

    private String relative(Path file) {
        return this.module.relativize(file).toString().replace('\\', '/');
    }
}
