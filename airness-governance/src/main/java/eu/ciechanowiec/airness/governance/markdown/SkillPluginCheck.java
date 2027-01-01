package eu.ciechanowiec.airness.governance.markdown;

import eu.ciechanowiec.airness.governance.Findings;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The shared settings of Claude Code enable no plugin that has the same name as a skill of the repository.
 *
 * <p>An agent would see two skills for one topic, and the plugin may bring back a text the repository's skill changed
 * because it contradicted a check. The setting is reported and never changed.
 */
public final class SkillPluginCheck {

    private static final String DUPLICATED
        = "Claude Code plugins enabled beside a skill of the same name, so an agent sees two skills for one topic";
    private static final char MARKETPLACE = '@';

    private final Set<String> skills;
    private final List<String> enabled;

    /**
     * Reads which skills the working tree holds.
     *
     * @param root    the working tree root
     * @param enabled the plugins the shared settings enable, each as {@code <name>@<marketplace>}
     */
    public SkillPluginCheck(Path root, Collection<String> enabled) {
        this.skills = new SkillLinks(root).skills();
        this.enabled = List.copyOf(enabled);
    }

    /**
     * Every enabled plugin that has the name of a skill.
     *
     * @return the verdict of the one rule
     */
    public List<Findings> findings() {
        return List.of(new Findings(DUPLICATED, this.enabled.stream().flatMap(this::duplicated).toList()));
    }

    private Stream<String> duplicated(String plugin) {
        return this.skills.stream()
            .filter(skill -> plugin.startsWith(skill + MARKETPLACE))
            .map(
                skill -> "the plugin " + plugin + " has the name of the skill " + SkillLinks.SKILLS.resolve(skill)
                    + " (set \"" + plugin + "\" to false under enabledPlugins in .claude/settings.json)"
            );
    }
}
