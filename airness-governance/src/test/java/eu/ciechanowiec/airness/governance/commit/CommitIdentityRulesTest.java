package eu.ciechanowiec.airness.governance.commit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The identity rules refuse a commit that records an AI agent as its author or committer, in each form an
 * agent account writes its name and address, and pass a person or a bot that only shares a word with one.
 */
class CommitIdentityRulesTest {

    private static final String JANE = "Jane Doe";
    private static final CommitIdentity PERSON = new CommitIdentity(JANE, "jane@example.org");

    @Test
    void namesTheAuthorAnAgentRecordedItselfAs() {
        CommitIdentity agent = new CommitIdentity("Claude", "noreply@anthropic.com");
        assertEquals(
            List.of("Commit author is an AI agent: Claude <noreply@anthropic.com>"),
            CommitIdentityRules.validate(agent, PERSON),
            "an agent recorded as author is attributed the change and named in the finding"
        );
    }

    @Test
    void namesTheCommitterAnAgentRecordedItselfAs() {
        CommitIdentity agent = new CommitIdentity("Copilot", "198982749+Copilot@users.noreply.github.com");
        assertEquals(
            List.of("Commit committer is an AI agent: Copilot <198982749+Copilot@users.noreply.github.com>"),
            CommitIdentityRules.validate(PERSON, agent),
            "an agent that only committed a person's change still recorded itself in the commit"
        );
    }

    @Test
    void namesBothRolesWhenTheAgentFilledBoth() {
        CommitIdentity agent = new CommitIdentity("claude[bot]", "209825114+claude[bot]@users.noreply.github.com");
        assertEquals(2, CommitIdentityRules.validate(agent, agent).size(), "each role is its own finding");
    }

    @Test
    void rejectsTheIdentityEachCloudAgentCommitsUnder() {
        Stream.of(
            new CommitIdentity("claude[bot]", "209825114+claude[bot]@users.noreply.github.com"),
            new CommitIdentity("Claude Code", "claude@example.org"),
            new CommitIdentity("copilot-swe-agent[bot]", "198982749+Copilot@users.noreply.github.com"),
            new CommitIdentity("GitHub Copilot", "copilot@example.org"),
            new CommitIdentity("Cursor Agent", "cursoragent@cursor.com"),
            new CommitIdentity("chatgpt-codex-connector[bot]", "codex@example.org"),
            new CommitIdentity("Codex CLI", "codex@example.org"),
            new CommitIdentity(
                "devin-ai-integration[bot]", "158243242+devin-ai-integration[bot]@users.noreply.github.com"
            ),
            new CommitIdentity("gemini-code-assist[bot]", "gemini@example.org"),
            new CommitIdentity("google-labs-jules[bot]", "161369871+google-labs-jules[bot]@users.noreply.github.com"),
            new CommitIdentity("openhands", "openhands@all-hands.dev"),
            new CommitIdentity("Amp", "amp@ampcode.com"),
            new CommitIdentity("aider", "aider@example.org")
        ).forEach(
            agent -> assertEquals(
                1, CommitIdentityRules.validate(agent, PERSON).size(),
                "the identity an agent commits under attributes the change to it: " + agent
            )
        );
    }

    @Test
    void readsAnAgentAddressUnderAnyPersonsName() {
        Stream.of(
            new CommitIdentity(JANE, "noreply@anthropic.com"),
            new CommitIdentity(JANE, "NoReply@Anthropic.com"),
            new CommitIdentity(JANE, "cursoragent@cursor.com"),
            new CommitIdentity("Release Bot", "bot@all-hands.dev"),
            new CommitIdentity(JANE, "jane@ampcode.com"),
            new CommitIdentity(JANE, "198982749+Copilot@users.noreply.github.com"),
            new CommitIdentity(JANE, "claude[bot]@users.noreply.github.com")
        ).forEach(
            agent -> assertEquals(
                1, CommitIdentityRules.validate(agent, PERSON).size(),
                "an address an agent signs with names the agent, whatever the name beside it says: " + agent
            )
        );
    }

    @Test
    void readsAnAgentNameInAnyCase() {
        Stream.of("CLAUDE", "claude", "Claude", "COPILOT-SWE-AGENT[BOT]", "cursor agent").forEach(
            name -> assertEquals(
                1, CommitIdentityRules.validate(new CommitIdentity(name, "x@example.org"), PERSON).size(),
                "git keeps the name as typed, and the agent is the same in every case: " + name
            )
        );
    }

    @Test
    void passesPeopleAndBotsThatOnlyShareAWordWithAnAgent() {
        Stream.of(
            PERSON,
            new CommitIdentity("Claude Monet", "claude@monet.example"),
            new CommitIdentity("Ampere Jones", "ampere@example.org"),
            new CommitIdentity("Jules Verne", "jules@example.org"),
            new CommitIdentity(JANE, "jane@anthropic.com"),
            new CommitIdentity(JANE, "jane@cursor.com"),
            new CommitIdentity(JANE, "12345+janedoe@users.noreply.github.com"),
            new CommitIdentity("dependabot[bot]", "49699333+dependabot[bot]@users.noreply.github.com"),
            new CommitIdentity("renovate[bot]", "29139614+renovate[bot]@users.noreply.github.com"),
            new CommitIdentity("github-actions[bot]", "41898282+github-actions[bot]@users.noreply.github.com"),
            new CommitIdentity("GitHub", "noreply@github.com"),
            new CommitIdentity("", "")
        ).forEach(
            identity -> assertTrue(
                CommitIdentityRules.validate(identity, identity).isEmpty(),
                "a person, a vendor's employee, or a bot that is no AI agent is not an agent: " + identity
            )
        );
    }
}
