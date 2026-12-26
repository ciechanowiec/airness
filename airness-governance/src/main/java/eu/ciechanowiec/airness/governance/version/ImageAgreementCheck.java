package eu.ciechanowiec.airness.governance.version;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.container.ImageReference;
import eu.ciechanowiec.airness.governance.container.NamedImage;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The repository names one version of each image, however many files name the image.
 *
 * <p>The variant written after the version may differ, since a Dockerfile builds in {@code 25-jdk} and ships
 * {@code 25-jre-alpine}. The version may not, and it is compared as written: {@code 18} moves where {@code 18.4}
 * doesn't, so the two differ. An official image read through the mirror of AWS is the image Docker Hub serves.
 * References that share a tag in one registry also share its digest, or carry none.
 *
 * <p>A tag that starts with no version, such as {@code nonroot}, is compared by its digest alone, because nothing
 * tells whether it names a version or a variant. A reference that still carries a variable is passed over.
 */
public final class ImageAgreementCheck {

    private static final String HEADLINE = "Images the repository names in more than one version (name one everywhere)";
    private static final Pattern VERSION = Pattern.compile("^v?(?<version>\\d+(?:\\.\\d+)*(?:_\\d+)?)(?=$|[-_])");

    private final int scanned;
    private final List<String> offences;

    /**
     * Compares every image with the others of its repository.
     *
     * @param images every image the repository names
     */
    public ImageAgreementCheck(Collection<NamedImage> images) {
        List<Named> named = images.stream().distinct()
            .map(image -> new Named(ImageReference.parse(image.reference()), image.location()))
            .filter(image -> !image.reference().unresolved())
            .toList();
        this.scanned = named.size();
        this.offences = named.stream()
            .collect(Collectors.groupingBy(image -> image.reference().product(), TreeMap::new, Collectors.toList()))
            .entrySet().stream()
            .flatMap(entry -> offences(entry.getKey(), entry.getValue()))
            .toList();
    }

    /**
     * How many references were compared, which a caller logs so the reach of a clean verdict is on record.
     *
     * @return the number of references
     */
    public int scanned() {
        return this.scanned;
    }

    /**
     * Every image named in more than one version, with each version and every place that names it.
     *
     * @return the single verdict this check produces
     */
    public List<Findings> findings() {
        return List.of(new Findings(HEADLINE, this.offences));
    }

    private static Stream<String> offences(String repository, List<Named> images) {
        List<Named> versioned = images.stream().filter(image -> image.version().isPresent()).toList();
        long versions = versioned.stream().map(Named::version).distinct().count();
        return versions > 1 ? Stream.of(Differences.of(repository, versioned, Named::tag, Named::location))
            : digests(images);
    }

    // The tags pinned to more than one digest, or pinned in one place and left to move in another.
    private static Stream<String> digests(List<Named> images) {
        Map<String, List<Named>> tags = images.stream()
            .collect(Collectors.groupingBy(Named::tagged, TreeMap::new, Collectors.toList()));
        return tags.values().stream()
            .filter(tagged -> tagged.stream().map(Named::digest).distinct().count() > 1)
            .map(
                tagged -> Differences.of(
                    tagged.getFirst().reference().repository(), tagged, Named::pinned, Named::location
                )
            );
    }

    private record Named(ImageReference reference, String location) {

        String tag() {
            return this.reference.tag().orElse("");
        }

        // The tag in the registry the reference points at, since a mirror may pack the same tag under another digest.
        String tagged() {
            return this.reference.repository() + ':' + this.tag();
        }

        String digest() {
            return this.reference.digest().orElse("no digest");
        }

        String pinned() {
            return this.reference.tag().map(tag -> tag + " with ").orElse("") + this.digest();
        }

        Optional<String> version() {
            return Optional.of(VERSION.matcher(this.tag())).filter(Matcher::find)
                .map(matched -> matched.group("version"));
        }
    }
}
