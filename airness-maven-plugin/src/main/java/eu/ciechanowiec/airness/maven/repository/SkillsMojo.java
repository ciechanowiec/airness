package eu.ciechanowiec.airness.maven.repository;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.governance.markdown.SkillLinks;
import eu.ciechanowiec.airness.governance.markdown.SkillLockCheck;
import eu.ciechanowiec.airness.governance.markdown.SkillManifestCheck;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Every agent skill is stored once, reaches every agent, and carries the frontmatter an agent needs to discover and
 * invoke it. No lock file of a skill installer stands beside them.
 */
@Mojo(name = "skills", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public final class SkillsMojo extends AbstractRepositoryMojo {

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        SkillManifestCheck check = new SkillManifestCheck(root);
        this.getLog().info("Agent skill manifests read " + check.scanned() + " SKILL.md file(s)");
        return Stream.of(check.findings(), new SkillLinks(root).findings(), new SkillLockCheck(root).findings())
            .flatMap(List::stream)
            .toList();
    }
}
