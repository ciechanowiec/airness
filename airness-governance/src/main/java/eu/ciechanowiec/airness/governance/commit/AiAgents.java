package eu.ciechanowiec.airness.governance.commit;

import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * The AI agents the commit attribution ban knows by name and by address. Both the message rules and the
 * identity rules read these lists, so an agent added here is refused in a trailer and as an author alike.
 */
@UtilityClass
final class AiAgents {

    /**
     * Agents whose names say nothing else in a credit, so a message rule may read them anywhere a credit
     * trailer or a generated-by line names its subject.
     */
    static final List<String> NAMES = List.of(
        "claude", "anthropic", "copilot", "cursor", "codex", "chatgpt", "gpt", "gemini", "devin", "aider"
    );

    /**
     * Agents whose names are ordinary words or names in prose, such as "amp". A message rule reads them
     * only inside a credit trailer, the one place in a message where such a word names an agent.
     */
    static final List<String> WORD_NAMES = List.of("openhands", "amp", "jules");

    /**
     * The mail domains that belong to an agent product alone, so any address there signs for an agent.
     */
    static final List<String> DOMAINS = List.of("all-hands.dev", "ampcode.com");
}
