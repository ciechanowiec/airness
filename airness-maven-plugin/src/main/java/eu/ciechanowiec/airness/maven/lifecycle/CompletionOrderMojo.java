package eu.ciechanowiec.airness.maven.lifecycle;

import eu.ciechanowiec.airness.maven.AbstractPreflightMojo;
import java.util.List;
import java.util.stream.Stream;
import javax.inject.Inject;
import lombok.SneakyThrows;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.lifecycle.internal.GoalTask;
import org.apache.maven.lifecycle.internal.LifecycleExecutionPlanCalculator;
import org.apache.maven.lifecycle.internal.LifecycleTask;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.project.MavenProject;

/**
 * Refuses, before anything is built, a module whose planned order would let an execution run after closing.
 *
 * <p>The closing step runs inside {@code airness:module-complete}, the last execution an Airness parent binds in
 * {@code verify}. Maven runs a project's own {@code verify} executions after every inherited one, and a goal
 * named on the command line after the whole lifecycle, so either would run after the closing step judged the
 * build. This reads the order Maven planned for the module and refuses both, and a signing planned before
 * completion, which could sign a file {@code verify} still rewrites. The same check runs again at completion. A
 * project binds its own steps to an earlier phase, such as {@code post-integration-test}, and signing to
 * {@code install}.
 */
@Mojo(name = "completion-order", defaultPhase = LifecyclePhase.VALIDATE, threadSafe = true)
public final class CompletionOrderMojo extends AbstractPreflightMojo {

    private final LifecycleExecutionPlanCalculator plans;

    /**
     * Uses Maven's own execution planner.
     *
     * @param plans Maven's execution planner
     */
    @Inject
    public CompletionOrderMojo(LifecycleExecutionPlanCalculator plans) {
        this.plans = plans;
    }

    @Override
    protected boolean applies() {
        return true;
    }

    @Override
    protected List<String> problems() {
        return problems(this.plans, this.session(), this.project());
    }

    /**
     * Everything that would run after the module completes, every signing that would run before it, and every
     * {@code verify} execution the project declares, in the order Maven planned for this invocation.
     *
     * @param plans   Maven's execution planner
     * @param session the session
     * @param project the module
     * @return one problem per execution, empty when completion is last
     */
    @SneakyThrows
    static List<String> problems(LifecycleExecutionPlanCalculator plans, MavenSession session, MavenProject project) {
        List<Object> tasks = session.getGoals().stream().map(CompletionOrderMojo::task).toList();
        CompletionOrder order = CompletionOrder.of(
            plans.calculateExecutionPlan(session, project, tasks, false).getMojoExecutions()
        );
        return Stream.of(order.late(), order.early(), order.declared(CompletionOrder.declaredBy(project)))
            .flatMap(List::stream)
            .toList();
    }

    private static Object task(String goal) {
        return goal.contains(":") ? new GoalTask(goal) : new LifecycleTask(goal);
    }
}
