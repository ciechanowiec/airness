package eu.ciechanowiec.airness.maven.image;

import eu.ciechanowiec.airness.maven.report.evidence.OsvAdvisory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

/**
 * The newer releases of a base worth naming as a repair: the one that answers the most findings, then the one that
 * answers the most of those the first leaves, and so on.
 *
 * <p>So a finding any release answers is answered by one of these, and none is taken for one no release answers only
 * because the best release leaves it.
 */
@UtilityClass
final class AnsweringReleases {

    /**
     * Chooses the releases.
     *
     * @param findings   the findings a newer base could answer
     * @param candidates the releases, in the order they are preferred on a tie
     * @param answers    whether a release answers a finding
     * @return each chosen release with the findings it answers and no release before it does, best first
     */
    static Map<ImageCandidate, Set<OsvAdvisory>> of(
        List<OsvAdvisory> findings, List<ImageCandidate> candidates, BiPredicate<ImageCandidate, OsvAdvisory> answers
    ) {
        Map<ImageCandidate, Set<OsvAdvisory>> chosen = new LinkedHashMap<>();
        List<OsvAdvisory> left = new ArrayList<>(findings);
        while (candidates.stream().anyMatch(candidate -> answersAny(candidate, left, answers))) {
            ImageCandidate best = candidates.stream().max(
                Comparator.comparingLong(candidate -> left.stream().filter(one -> answers.test(candidate, one)).count())
            ).orElseThrow();
            Set<OsvAdvisory> fixed = left.stream().filter(finding -> answers.test(best, finding))
                .collect(Collectors.toUnmodifiableSet());
            chosen.put(best, fixed);
            left.removeAll(fixed);
        }
        return chosen;
    }

    private static boolean answersAny(
        ImageCandidate candidate, List<OsvAdvisory> findings, BiPredicate<ImageCandidate, OsvAdvisory> answers
    ) {
        return findings.stream().anyMatch(finding -> answers.test(candidate, finding));
    }
}
