package eu.ciechanowiec.airness.governance.container;

import eu.ciechanowiec.airness.governance.Located;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * Reads service images except names that are guaranteed to be local build outputs.
 *
 * <p>A build declaration alone does not prevent Compose from pulling the image. Only a literal
 * {@code pull_policy: build} beside that declaration establishes local output. Even {@code never}
 * can run an image pulled into the platform cache earlier. Image variables with written defaults
 * resolve to those defaults. A variable pull policy cannot establish the local-output exemption.
 *
 * <p>The grammar this needs is a few keys wide, and it is read through {@link ComposeLines}, the reader
 * the other compose checks share: a mapping is one level of indentation deeper than its key. The lines
 * under {@code services} are grouped by the service that owns them, and each group is then asked for its
 * image. Anchors, {@code extends}, and the files a compose file includes are not followed. A file that
 * leans on them names its images in those places, and a reference nothing read is not a reference
 * nobody pulls, so a project that wants the verdict writes the image where the reader looks.
 */
@UtilityClass
public final class ComposeFile {

    static final String SERVICES = "services";

    private static final String IMAGE = "image";
    private static final String BUILD = "build";
    private static final String PULL_POLICY = "pull_policy";

    /**
     * Every service image that is not a guaranteed local build output.
     *
     * @param yaml the text of the file
     * @return the images with their service and line, in file order
     */
    public static List<Located<PulledImage>> images(CharSequence yaml) {
        Map<String, List<ComposeLine>> services = ComposeLines.of(yaml).stream()
            .filter(ComposeLine::atService)
            .filter(line -> !line.item())
            .collect(Collectors.groupingBy(ComposeLine::service, LinkedHashMap::new, Collectors.toList()));
        return services.values().stream().flatMap(properties -> image(properties).stream()).toList();
    }

    private static Optional<Located<PulledImage>> image(List<ComposeLine> properties) {
        return properties.stream()
            .filter(property -> IMAGE.equals(property.key()))
            .findFirst()
            .filter(_ -> !localBuild(properties))
            .map(
                property -> new Located<>(
                    property.line(), new PulledImage(property.service(), VariableDefaults.applied(property.value()))
                )
            );
    }

    private static boolean localBuild(List<ComposeLine> properties) {
        boolean built = properties.stream().anyMatch(property -> BUILD.equals(property.key()));
        boolean always = properties.stream().anyMatch(
            property -> PULL_POLICY.equals(property.key()) && BUILD.equals(property.value())
        );
        return built && always;
    }

    /**
     * One service of a compose file and the image it pulls.
     *
     * @param service the service name
     * @param image   the image reference, with variable defaults applied
     */
    public record PulledImage(String service, String image) {
    }
}
