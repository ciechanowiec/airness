package eu.ciechanowiec.airness.governance.container;

import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reports newer stable tags of the container images the repository itself names, beside the images the harness
 * owns, which {@link ContainerFreshnessCheck} reads.
 *
 * <p>A newer tag is one of the same line of tags: the same variant, such as {@code -alpine}, written in the same
 * scheme, with as many version levels, so a moving tag a registry publishes beside its releases is never offered
 * as one. The newest release within the current major version is reported as the update, and the newest of a later
 * major version on its own, since the first is a repair and the second is a change somebody decides on. A tag the
 * blocklist refuses is never offered: the newest allowed one is, and the refused one is named in a note.
 *
 * <p>Only a reference that names one release has a newer one. A reference carrying a variable, one nothing pins,
 * a digest alone, or a moving tag such as {@code 26-alpine} is passed over, since the blocklist already names what
 * is wrong with the first ones and a fresh pull of a moving tag finds its rebuild. A reference pinned by its tag
 * and digest is also checked for a tag that now names another digest, and its update names the replacing digest.
 *
 * <p>Every outcome is informational. A registry that answers but refuses an anonymous reader, as a private one
 * does, and a registry on this machine, leave the image unread, which is listed rather than reported current. A
 * registry that cannot be reached, or answers with a failure of its own, fails the check, as it does for the
 * images the harness owns.
 */
public final class ProjectImageFreshness {

    private static final String SEPARATOR = ", ";
    private static final String LOCAL_REGISTRY = "a registry on this machine is not read";

    private final int scanned;
    private final Map<Section, List<String>> sections;

    /**
     * Reads every release the repository names once, however many files name it.
     *
     * @param images     every image reference the repository writes, with where it writes it
     * @param registries the registries of the run
     * @param refusal    the reason the blocklist refuses a {@code repository:tag}, empty when it allows it
     */
    public ProjectImageFreshness(
        Collection<NamedImage> images, ImageRegistries registries, Function<String, Optional<String>> refusal
    ) {
        Map<String, List<String>> named = images.stream().collect(
            Collectors.groupingBy(
                NamedImage::reference, LinkedHashMap::new,
                Collectors.mapping(NamedImage::location, Collectors.toList())
            )
        );
        List<Inspection> inspected = named.entrySet().stream()
            .map(entry -> subject(entry.getKey(), String.join(SEPARATOR, entry.getValue())))
            .flatMap(Optional::stream)
            .map(subject -> subject.inspect(registries.registry(), refusal))
            .toList();
        this.scanned = inspected.size();
        this.sections = new EnumMap<>(Section.class);
        Stream.of(Section.values()).forEach(
            section -> this.sections.put(
                section, inspected.stream().map(inspection -> inspection.in(section)).flatMap(Optional::stream).toList()
            )
        );
    }

    /**
     * How many distinct releases the repository names were asked about.
     *
     * @return the count of references that name one release
     */
    public int scanned() {
        return this.scanned;
    }

    /**
     * Whether no reference has a newer release, of its line or of a later major version.
     *
     * @return whether every checked tag is current
     */
    public boolean current() {
        return this.lines(Section.UPDATES).isEmpty() && this.lines(Section.MAJORS).isEmpty();
    }

    /**
     * The lines of one section of the report.
     *
     * @param section the section
     * @return its informational lines, in the order the repository names the images
     */
    public List<String> lines(Section section) {
        return List.copyOf(this.sections.getOrDefault(section, List.of()));
    }

    // The release a reference names, or nothing for a reference that names none, which the blocklist judges.
    private static Optional<Subject> subject(String raw, String locations) {
        ImageReference reference = ImageReference.parse(raw);
        if (reference.unresolved() || reference.mutable()) {
            return Optional.empty();
        }
        return reference.tag().flatMap(VariantTag::from).filter(VariantTag::release).map(
            current -> new Subject(raw, locations, reference, current, DockerReference.of(reference, current.raw()))
        );
    }

    /**
     * One section of the report, with the heading it is printed under.
     */
    public enum Section {

        /**
         * The newest allowed release within the current major version.
         */
        UPDATES("The following stable project container image updates are available:"),

        /**
         * The newest allowed release of a later major version.
         */
        MAJORS("The following project container images have a newer major version:"),

        /**
         * A reference whose newest release the blocklist refuses, so the report stops short of it.
         */
        REFUSED("The following newest image releases are refused by name, so the update report stops short:"),

        /**
         * A tag pinned beside a digest that now names another digest.
         */
        DRIFTS("The following pinned project container tags now resolve to different digests:"),

        /**
         * A reference whose registry refused an anonymous reader, or is on this machine.
         */
        UNREAD("The following project container images are unread:");

        private final String heading;

        Section(String heading) {
            this.heading = heading;
        }

        /**
         * The heading the section is printed under.
         *
         * @return the heading
         */
        public String heading() {
            return this.heading;
        }
    }

    // One release a reference names, with every place the repository names it.
    private record Subject(
        String raw, String locations, ImageReference reference, VariantTag current,
        DockerReference image
    ) {

        Inspection inspect(ImageRegistry registries, Function<String, Optional<String>> refusal) {
            return this.local() ? Inspection.unread(this.named(LOCAL_REGISTRY)) : this.answered(registries, refusal);
        }

        // What the registry answered, or the image unread when the registry refused to show it.
        private Inspection answered(ImageRegistry registries, Function<String, Optional<String>> refusal) {
            try {
                return this.read(registries, refusal);
            } catch (RegistryRefusalException exception) {
                return Inspection.unread(this.named(exception.reason()));
            }
        }

        private Inspection read(ImageRegistry registries, Function<String, Optional<String>> refusal) {
            List<VariantTag> newer = registries.tags(this.image).stream()
                .map(VariantTag::from)
                .flatMap(Optional::stream)
                .filter(this.current::sameScheme)
                .filter(tag -> this.current.compareVersion(tag) < 0)
                .toList();
            Optional<String> note = newer.stream().max(VariantTag::compareVersion).flatMap(
                newest -> refusal.apply(this.candidate(newest)).map(
                    reason -> "%s: %s: the newest release %s is refused (%s), so the report stops short of it"
                        .formatted(this.locations, this.raw, newest.raw(), reason)
                )
            );
            List<VariantTag> allowed = newer.stream()
                .filter(tag -> refusal.apply(this.candidate(tag)).isEmpty())
                .toList();
            Optional<String> update = allowed.stream().filter(this.current::sameMajor)
                .max(VariantTag::compareVersion).map(tag -> this.replacement(registries, tag));
            Optional<String> major = allowed.stream().filter(tag -> !this.current.sameMajor(tag))
                .max(VariantTag::compareVersion).map(tag -> this.replacement(registries, tag));
            Optional<String> drift = this.reference.digest().flatMap(pin -> this.drift(registries, pin));
            return new Inspection(update, major, drift, note, Optional.empty());
        }

        // The spelling the blocklist reads a candidate in.
        private String candidate(VariantTag tag) {
            return this.reference.repository() + ':' + tag.raw();
        }

        // The reference that replaces this one, in the spelling the file chose, pinned when this one is.
        private String replacement(ImageRegistry registries, VariantTag tag) {
            String pin = this.reference.digest().map(_ -> "@" + registries.digest(this.image, tag.raw())).orElse("");
            return this.locations + ": " + this.raw + " -> " + this.reference.written() + ':' + tag.raw() + pin;
        }

        private Optional<String> drift(ImageRegistry registries, String pin) {
            String now = registries.digest(this.image, this.current.raw());
            return pin.equals(now) ? Optional.empty() : Optional.of(
                this.locations + ": " + this.reference.written() + ':' + this.current.raw() + " is pinned to " + pin
                    + " but now resolves to " + now
            );
        }

        private boolean local() {
            return this.image.host().filter(ImageReference::onThisMachine).isPresent();
        }

        private String named(String reason) {
            return this.locations + ": " + this.raw + " - " + reason;
        }
    }

    private record Inspection(
        Optional<String> update, Optional<String> major, Optional<String> drift, Optional<String> refused,
        Optional<String> unread
    ) {

        Optional<String> in(Section section) {
            return switch (section) {
                case UPDATES -> this.update;
                case MAJORS -> this.major;
                case REFUSED -> this.refused;
                case DRIFTS -> this.drift;
                case UNREAD -> this.unread;
            };
        }

        static Inspection unread(String line) {
            return new Inspection(
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(line)
            );
        }
    }
}
