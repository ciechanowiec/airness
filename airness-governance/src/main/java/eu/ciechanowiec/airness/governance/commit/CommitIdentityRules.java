package eu.ciechanowiec.airness.governance.commit;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.experimental.UtilityClass;

/**
 * The half of the attribution ban a commit message cannot hold: a commit records no AI agent as its
 * author or committer. Git keeps both identities in the commit object beside the message, so a cloud
 * agent that commits under its own account leaves a clean message and is seen only here.
 *
 * <p>A name is an agent's when every word of it is an agent's name or one of the words agent accounts
 * add to that name, such as "bot", "agent" or "swe", and at least one word is an agent's name. That reads
 * {@code claude[bot]}, {@code Cursor Agent} and {@code google-labs-jules[bot]} as agents, while a person
 * whose name only contains an agent's word, such as {@code Ampere Jones} or {@code Claude Monet}, and a
 * bot that is no AI agent, such as {@code dependabot[bot]} or {@code github-actions[bot]}, pass. A name
 * that is an agent's name alone, such as {@code Devin}, is read as the agent, as a credit trailer naming
 * it is. An address is an agent's when it is one an agent signs with, sits in a domain only agents use,
 * or is the GitHub no-reply address of an account whose login is an agent's name.
 */
@UtilityClass
final class CommitIdentityRules {

    /**
     * The words agent accounts put beside the agent's name, each one taken from a login or display name
     * an agent commits under: {@code copilot-swe-agent}, {@code devin-ai-integration},
     * {@code chatgpt-codex-connector}, {@code gemini-code-assist}, {@code google-labs-jules},
     * {@code Codex CLI}, {@code GitHub Copilot}, and the {@code [bot]} suffix GitHub adds to an app.
     */
    private static final Set<String> QUALIFIERS = Set.of(
        "agent", "ai", "assist", "assistant", "bot", "cli", "code", "coding", "connector", "github", "google",
        "integration", "labs", "microsoft", "openai", "swe"
    );
    private static final Set<String> AGENT_WORDS = Stream.concat(
        AiAgents.NAMES.stream(), AiAgents.WORD_NAMES.stream()
    ).collect(Collectors.toUnmodifiableSet());
    /**
     * The fixed addresses agents sign with outside GitHub, at a vendor whose people also commit under the
     * vendor's domain, so the address is listed rather than the domain.
     */
    private static final Set<String> ADDRESSES = Set.of("noreply@anthropic.com", "cursoragent@cursor.com");
    private static final Pattern WORD_BREAK = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern GITHUB_NO_REPLY = Pattern.compile("(?:\\d+\\+)?(.+)@users\\.noreply\\.github\\.com");
    private static final char DOMAIN_MARK = '@';

    static List<String> validate(CommitIdentity author, CommitIdentity committer) {
        return Stream.of(violation("author", author), violation("committer", committer))
            .flatMap(Optional::stream)
            .toList();
    }

    private static Optional<String> violation(String role, CommitIdentity identity) {
        boolean agent = isAgentName(identity.name()) || isAgentAddress(identity.email());
        return agent
            ? Optional.of("Commit %s is an AI agent: %s".formatted(role, identity))
            : Optional.empty();
    }

    private static boolean isAgentName(String name) {
        List<String> words = Arrays.stream(WORD_BREAK.split(name.toLowerCase(Locale.ROOT)))
            .filter(word -> !word.isEmpty())
            .toList();
        return words.stream().anyMatch(AGENT_WORDS::contains)
            && words.stream().allMatch(word -> AGENT_WORDS.contains(word) || QUALIFIERS.contains(word));
    }

    private static boolean isAgentAddress(String email) {
        String address = email.strip().toLowerCase(Locale.ROOT);
        String domain = address.substring(address.lastIndexOf(DOMAIN_MARK) + 1);
        Matcher noReply = GITHUB_NO_REPLY.matcher(address);
        boolean agentAccount = noReply.matches() && isAgentName(noReply.group(1));
        return ADDRESSES.contains(address) || AiAgents.DOMAINS.contains(domain) || agentAccount;
    }
}
