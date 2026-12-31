package eu.ciechanowiec.airness.governance.software;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * Prints each license text once. Files that differ only in their copyright notices become one text with the notices of
 * every component beside it.
 */
@UtilityClass
public final class SharedLicenses {

    /**
     * Groups the files of the components.
     *
     * @param files every license and notice file
     * @return the texts, the one most components provide first
     */
    public static List<SharedLicense> of(Collection<LicenseFile> files) {
        Map<String, List<LicenseFile>> identical = files.stream().collect(
            Collectors.groupingBy(LicenseFile::normalized, LinkedHashMap::new, Collectors.toList())
        );
        Map<String, Map<List<String>, Copies>> texts = identical.entrySet().stream().map(SharedLicenses::copies)
            .collect(
                Collectors.groupingBy(
                    copies -> copies.split().key(), LinkedHashMap::new, Collectors.toMap(
                        copies -> copies.split().notices(), copies -> copies, Copies::joined, LinkedHashMap::new
                    )
                )
            );
        return texts.values().stream().map(Map::values).map(SharedLicenses::text)
            .sorted(Comparator.comparingInt(SharedLicenses::owners).reversed()).toList();
    }

    private static Copies copies(Map.Entry<String, List<LicenseFile>> identical) {
        List<LicenseFile> files = identical.getValue();
        return Copies.of(
            NoticeSplit.of(identical.getKey(), files.stream().map(LicenseFile::name).toList()), files
        );
    }

    // A notice that all the components share stays in the text, unless the texts would then differ.
    private static SharedLicense text(Collection<Copies> copies) {
        Set<String> shared = new LinkedHashSet<>(copies.iterator().next().split().notices());
        copies.forEach(copy -> shared.retainAll(copy.split().notices()));
        boolean same = copies.stream().map(copy -> copy.split().keeping(shared).key()).distinct().count() == 1;
        Set<String> kept = same ? shared : Set.of();
        return new SharedLicense(
            copies.iterator().next().split().keeping(kept).body(), !kept.isEmpty(),
            copies.stream().map(
                copy -> new SharedLicense.Owner(copy.split().keeping(kept).notices(), copy.references())
            ).toList()
        );
    }

    private static int owners(SharedLicense text) {
        return text.owners().stream().mapToInt(owner -> owner.references().size()).sum();
    }

    /**
     * Components whose files carry the same notices around the same text.
     *
     * @param split      the file
     * @param references the components
     */
    private record Copies(NoticeSplit split, List<String> references) {

        static Copies of(NoticeSplit split, Collection<LicenseFile> files) {
            return new Copies(split, files.stream().map(LicenseFile::reference).distinct().toList());
        }

        Copies joined(Copies other) {
            List<String> both = new ArrayList<>(this.references);
            both.addAll(other.references);
            return new Copies(this.split, both.stream().distinct().toList());
        }
    }
}
