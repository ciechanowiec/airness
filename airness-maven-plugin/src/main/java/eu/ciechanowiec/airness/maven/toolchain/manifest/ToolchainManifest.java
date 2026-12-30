package eu.ciechanowiec.airness.maven.toolchain.manifest;

import eu.ciechanowiec.airness.governance.report.ReportPackage;
import eu.ciechanowiec.airness.governance.report.ReportUse;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * The toolchain one Airness release pins, as {@code .airness/toolchain.properties} declares it.
 *
 * <p>It is read from the copy the plugin jar carries, which the assets check holds the repository's own copy to,
 * so no file of a governed project can change what its build is held to. A key suffixed with a platform applies on
 * that platform and replaces the unsuffixed one there, as the installer reads it.
 *
 * @param pins every key of the manifest with its value
 */
public record ToolchainManifest(Map<String, String> pins) {

    private static final String RESOURCE = "/airness/files/generic/.airness/toolchain.properties.asset";
    private static final String VERSION = ".version";
    private static final Map<String, String> SYSTEMS = Map.of("linux", "linux", "mac os x", "macos");
    private static final Map<String, String> ARCHITECTURES = Map.of(
        "amd64", "x64", "x86_64", "x64", "aarch64", "arm64", "arm64", "arm64"
    );
    private static final List<String> PLATFORMS = List.of("linux-x64", "linux-arm64", "macos-arm64");

    /**
     * Copies the pins, so the manifest cannot change after it was read.
     *
     * @param pins every key of the manifest with its value
     */
    public ToolchainManifest {
        pins = Map.copyOf(pins);
    }

    /**
     * The manifest the installed Airness release ships.
     *
     * @return the manifest
     * @throws IllegalStateException when the plugin jar carries no manifest
     * @throws UncheckedIOException  when the manifest cannot be read
     */
    public static ToolchainManifest shipped() {
        URL resource = Optional.ofNullable(ToolchainManifest.class.getResource(RESOURCE)).orElseThrow(
            () -> new IllegalStateException("The plugin jar carries no toolchain manifest at " + RESOURCE)
        );
        try (InputStream input = resource.openStream()) {
            return read(input);
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read the toolchain manifest", exception);
        }
    }

    /**
     * Reads a manifest in the format of {@code .airness/toolchain.properties}.
     *
     * @param input the manifest, as UTF-8 text
     * @return the manifest
     * @throws IOException when the text cannot be read
     */
    public static ToolchainManifest read(InputStream input) throws IOException {
        Properties pins = new Properties();
        try (Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            pins.load(reader);
        }
        return new ToolchainManifest(
            pins.stringPropertyNames().stream().collect(Collectors.toUnmodifiableMap(key -> key, pins::getProperty))
        );
    }

    /**
     * Every tool the manifest pins a version of, by name in alphabetical order.
     *
     * @return the tools
     */
    public List<String> tools() {
        return this.pins.keySet().stream()
            .filter(key -> key.endsWith(VERSION))
            .map(key -> key.substring(0, key.length() - VERSION.length()))
            .sorted()
            .toList();
    }

    /**
     * The exact release of a tool the manifest pins.
     *
     * @param tool the tool
     * @return the release
     * @throws IllegalArgumentException when the manifest pins no such tool
     */
    public String version(String tool) {
        return this.pin(tool, "version").orElseThrow(
            () -> new IllegalArgumentException("The toolchain manifest pins no tool named " + tool)
        );
    }

    /**
     * Where a tool is installed.
     *
     * @param tool the tool
     * @return the scope, everywhere when the manifest names none
     */
    public ToolScope scope(String tool) {
        return this.pin(tool, "scope").map(ToolScope::named).orElse(ToolScope.EVERYWHERE);
    }

    /**
     * The oldest release of a tool a machine outside the dev container may run.
     *
     * @param tool the tool
     * @return the release, empty when the manifest names none
     */
    public Optional<String> minimum(String tool) {
        return this.pin(tool, "minimum");
    }

    /**
     * The Playwright revision of a browser the manifest pins, which names the directory Playwright looks for it in.
     *
     * @param tool the tool
     * @return the revision, empty for a tool that is no Playwright browser
     */
    public Optional<String> revision(String tool) {
        return this.pin(tool, "revision");
    }

    /**
     * Where a tool a program finds in the directory that holds it lies, beneath the toolchain.
     *
     * @param tool the tool
     * @return the directory its archive unpacks into, empty for a tool that joins the path
     */
    public Optional<String> directory(String tool) {
        return this.pin(tool, "directory");
    }

    /**
     * The environment variable that names a tool's home.
     *
     * @param tool the tool
     * @return the variable, empty when the tool reads none
     */
    public Optional<String> variable(String tool) {
        return this.pin(tool, "variable");
    }

    /**
     * A key of a tool on one platform: the value suffixed with the platform, or else the one for every platform.
     *
     * @param tool     the tool
     * @param key      the key, such as {@code sha256}
     * @param platform the platform, such as {@code macos-arm64}
     * @return the value, empty when the manifest names none
     */
    public Optional<String> value(String tool, String key, String platform) {
        return Optional.ofNullable(this.pins.get(tool + '.' + key + '.' + platform)).or(() -> this.pin(tool, key));
    }

    /**
     * A tool as the compliance report lists it: a build tool named by the archive the toolchain installs.
     *
     * @param tool     the tool
     * @param purl     the tool's package address, without a qualifier
     * @param platform the platform whose archive is named, such as {@code macos-arm64}
     * @param module   the module the tool is listed under
     * @return the package, whose address carries the SHA-256 of the archive
     * @throws IllegalStateException when the manifest pins no archive or license of the tool for the platform
     */
    public ReportPackage listed(String tool, String purl, String platform, String module) {
        return new ReportPackage(
            purl + "?checksum=sha256:" + this.required(tool, "sha256", platform),
            List.of(this.required(tool, "license", platform)), List.of(ReportUse.tool(module)), Map.of()
        );
    }

    /**
     * The platform of the machine this JVM runs on.
     *
     * @return the platform, such as {@code linux-x64}
     * @throws IllegalStateException when the toolchain supports no such platform
     */
    public static String platform() {
        return platform(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
    }

    /**
     * The platform of a machine, named as the manifest suffixes its keys.
     *
     * @param system       the {@code os.name} system property
     * @param architecture the {@code os.arch} system property
     * @return the platform, such as {@code linux-x64}
     * @throws IllegalStateException when the toolchain supports no such platform
     */
    public static String platform(String system, String architecture) {
        Optional<String> named = Optional.ofNullable(SYSTEMS.get(system.toLowerCase(Locale.ROOT)));
        Optional<String> machine = Optional.ofNullable(ARCHITECTURES.get(architecture.toLowerCase(Locale.ROOT)));
        return named.flatMap(os -> machine.map(arch -> os + '-' + arch)).filter(PLATFORMS::contains).orElseThrow(
            () -> new IllegalStateException(
                "The Airness toolchain supports " + String.join(", ", PLATFORMS) + ", not " + system + ' '
                    + architecture
            )
        );
    }

    private String required(String tool, String key, String platform) {
        return this.value(tool, key, platform).orElseThrow(
            () -> new IllegalStateException("The toolchain manifest names no " + tool + '.' + key + " for " + platform)
        );
    }

    private Optional<String> pin(String tool, String key) {
        return Optional.ofNullable(this.pins.get(tool + '.' + key));
    }
}
