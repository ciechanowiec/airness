package org.sample;

import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Observable whole-request binding through the production Spring resolvers.
 */
@RestController
public final class Parameters {

    /**
     * Returns every submitted parameter and its first value.
     *
     * @param values the complete request parameters
     * @return the sorted parameters
     */
    @GetMapping("/parameters")
    public String all(@RequestParam Map<String, String> values) {
        return joined(values);
    }

    /**
     * Preserves every value supplied under each parameter name.
     *
     * @param values the complete repeated parameters
     * @return the sorted parameters with their values in submission order
     */
    @GetMapping("/repeated")
    public String repeated(@RequestParam MultiValueMap<String, String> values) {
        return values.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .map(entry -> entry.getKey() + "=" + String.join("/", entry.getValue()))
            .collect(Collectors.joining(","));
    }

    /**
     * Demonstrates that a whole-request map ignores individual-value settings.
     *
     * @param renamed the complete request parameters
     * @return the sorted parameters without a synthetic default value
     */
    @GetMapping("/ignored")
    public String ignored(@RequestParam(required = true, defaultValue = "fallback") Map<String, String> renamed) {
        return joined(renamed);
    }

    /**
     * Keeps an explicitly named map on Spring's individual-parameter path.
     *
     * @param payload the required named value
     * @return the converted named value
     */
    @GetMapping("/named")
    public String named(@RequestParam(name = "payload", required = true) Map<String, String> payload) {
        return joined(payload);
    }

    /**
     * Exercises the fixture's ordinary failure advice.
     *
     * @param message the explicit failure description
     * @return no normal response
     * @throws IllegalArgumentException for the requested failure
     */
    @GetMapping("/failure")
    public String failure(@RequestParam(name = "message", required = true) String message) {
        throw new IllegalArgumentException(message);
    }

    private static String joined(Map<String, String> values) {
        return values.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining(","));
    }
}
