package eu.ciechanowiec.airness.governance.markdown;

import java.util.Map;
import lombok.experimental.UtilityClass;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * The file beside a skill manifest that tells Codex whether it may start the skill on its own.
 *
 * <p>Claude Code and GitHub Copilot read {@code disable-model-invocation} in the manifest itself. Codex ignores that
 * key and reads {@code policy.allow_implicit_invocation} here, which is {@code true} unless the file says otherwise.
 */
@UtilityClass
final class CodexSkillPolicy {

    /**
     * Where the file stands, relative to the directory of the skill.
     */
    static final String FILE = "agents/openai.yaml";
    private static final String POLICY = "policy";
    private static final String IMPLICIT = "allow_implicit_invocation";

    /**
     * Whether Codex starts the skill only when it is named.
     *
     * @param yaml the content of the file
     * @return whether the file forbids an implicit start, {@code false} for a file that does not parse, which the
     * check of data files reports
     */
    static boolean manualOnly(String yaml) {
        try {
            Object content = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
            return content instanceof Map<?, ?> settings
                && settings.get(POLICY) instanceof Map<?, ?> policy
                && Boolean.FALSE.equals(policy.get(IMPLICIT));
        } catch (YAMLException _) {
            return false;
        }
    }
}
