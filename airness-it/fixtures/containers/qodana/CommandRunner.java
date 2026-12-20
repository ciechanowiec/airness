package org.sample;

/**
 * Reads twelve request shapes of its own project.
 *
 * <p>Twelve is over the cap the dropped inspection held a class to and under the cap ClassCoupling
 * declares, so the class is exactly what the change let a consumer write.
 */
public final class CommandRunner {

    /**
     * Reads the request shapes a project starts with.
     *
     * @return what those requests describe
     */
    public String opening() {
        return new CommandRequest.Init("root").description()
            + new CommandRequest.Lint("source").description()
            + new CommandRequest.Build("target").description()
            + new CommandRequest.Clean("scope").description();
    }

    /**
     * Reads the request shapes a project finishes with.
     *
     * @return what those requests describe
     */
    public String closing() {
        return new CommandRequest.Format("style").description()
            + new CommandRequest.Publish("registry").description()
            + new CommandRequest.Report("findings").description()
            + new CommandRequest.Verify("rules").description();
    }

    /**
     * Reads a repeated run.
     *
     * @return what the repeated run reports in
     */
    public String repeated() {
        CommandRequest request = new CommandRequest.Watch("changes");
        ParseResult result = new ParseResult(request.description());
        OutputFormat output = OutputFormat.of(result.name());
        return output.name();
    }
}
