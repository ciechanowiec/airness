package eu.ciechanowiec.airness.maven.jq;

import eu.ciechanowiec.airness.governance.Findings;
import eu.ciechanowiec.airness.maven.AbstractRepositoryMojo;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * Every jq filter of the repository is a function of a module jq compiles, a test of the repository covers it, and no
 * shell script carries a program that belongs in a module.
 *
 * <p>The jq that runs is the one on the path, which the {@code toolchain} goal holds to the release the toolchain
 * manifest pins.
 */
@Mojo(name = "jq", defaultPhase = LifecyclePhase.PROCESS_TEST_CLASSES, threadSafe = true)
public final class JqMojo extends AbstractRepositoryMojo {

    @Override
    protected List<Findings> findings() {
        Path root = this.repositoryRoot();
        JqFiles files = JqFiles.of(root);
        InlinePrograms programs = new InlinePrograms(root);
        if (files.present()) {
            JqRun.ran(this.session().getRepositorySession().getData());
        }
        this.getLog().info(
            "jq read %d module(s), %d test file(s) and %d shell script(s)".formatted(
                files.modules().size(), files.tests().size(), programs.scanned()
            )
        );
        return Stream.concat(files.findings().stream(), Stream.of(programs.findings())).toList();
    }
}
