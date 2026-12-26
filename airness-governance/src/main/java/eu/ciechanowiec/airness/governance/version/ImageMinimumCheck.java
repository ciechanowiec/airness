package eu.ciechanowiec.airness.governance.version;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.util.List;
import java.util.Optional;

/**
 * No image runs a database or a cache older than the minimum {@link DataStore} sets.
 *
 * @param images every image the repository names
 */
public record ImageMinimumCheck(List<NamedImage> images) {

    private static final String HEADLINE = "Images of a database or a cache older than the version Airness requires";

    /**
     * Copies the images, so the check cannot change after it was asked for.
     *
     * @param images every image the repository names
     */
    public ImageMinimumCheck {
        images = List.copyOf(images);
    }

    /**
     * Every image below its minimum.
     *
     * @return the single verdict this check produces
     */
    public List<Findings> findings() {
        return List.of(
            new Findings(
                HEADLINE, this.images.stream().flatMap(image -> offence(image).stream()).distinct().toList()
            )
        );
    }

    private static Optional<String> offence(NamedImage image) {
        return DataStore.of(image).flatMap(
            product -> product.version(image)
                .flatMap(version -> product.outdated(image.location(), image.reference(), version))
        );
    }
}
