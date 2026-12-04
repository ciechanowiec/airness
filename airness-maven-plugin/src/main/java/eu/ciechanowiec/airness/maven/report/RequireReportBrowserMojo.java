package eu.ciechanowiec.airness.maven.report;

import eu.ciechanowiec.airness.maven.AbstractPreflightMojo;
import java.util.List;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;

/**
 * The browser that prints the compliance report starts, asked before the build spends its time on anything else.
 *
 * <p>Extended verification prints the report in the closing step of its last module, minutes into the run, and a
 * failed closing step cannot be run again on its own. This starts the pinned browser at {@code validate}, as the
 * renderer starts it, so a missing browser or missing system libraries stop the build at once with the same
 * repair the renderer names.
 */
@Mojo(name = "require-report-browser", defaultPhase = LifecyclePhase.VALIDATE, threadSafe = true)
public final class RequireReportBrowserMojo extends AbstractPreflightMojo {

    @Override
    protected List<String> problems() {
        return ReportBrowser.problems(ReportBrowser.environment());
    }
}
