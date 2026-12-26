package eu.ciechanowiec.airness.maven.cloud;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.ciechanowiec.airness.governance.PublisherAnswers;
import eu.ciechanowiec.airness.governance.PublisherPage;
import java.util.List;

/**
 * When AWS ends the standard support of each release of an engine, read from endoflife.date, which needs no account.
 *
 * <p>A listing that cannot be read, and for which no recent answer stands in, fails rather than passes, as the rest
 * of version checking does.
 *
 * @param address the address the listings stand under
 * @param answers the last answers, which stand in for a listing that cannot be read
 */
public record SupportCalendar(String address, PublisherAnswers answers) {

    private static final String PUBLISHED = "https://endoflife.date/api/v1/products/";

    /**
     * The listings endoflife.date publishes.
     *
     * @param answers the last answers, which stand in for a listing that cannot be read
     * @return the calendar
     */
    public static SupportCalendar published(PublisherAnswers answers) {
        return new SupportCalendar(PUBLISHED, answers);
    }

    /**
     * Every release the listing of an engine names.
     *
     * @param engine the engine
     * @return the releases
     * @throws IllegalStateException when the listing cannot be read
     */
    List<ListedRelease> releases(AwsEngine engine) {
        String listing = this.address + engine.listing() + '/';
        return releases(
            engine, this.answers.answer(listing, () -> PublisherPage.listing(listing, page -> releases(engine, page)))
        );
    }

    private static List<ListedRelease> releases(AwsEngine engine, String page) {
        return json(page).path("result").path("releases").valueStream()
            .map(release -> ListedRelease.from(release, engine.support()))
            .toList();
    }

    private static JsonNode json(String page) {
        try {
            return new ObjectMapper().readTree(page);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A support listing is no JSON: " + exception.getMessage(), exception);
        }
    }
}
