package org.sample;

/**
 * Reaches every request shape a project offers.
 *
 * <p>The class names sixteen collaborators of its own project and none of the JDK, so it is what a
 * genuinely entangled class looks like once the JDK stops counting.
 */
public final class CommandRouter {

    /**
     * Routes the request shapes a project starts with.
     *
     * @param init  the start request
     * @param lint  the read-only request
     * @param build the producing request
     * @param clean the discarding request
     * @return what the four requests name
     */
    public String opening(
        CommandRequest.Init init, CommandRequest.Lint lint,
        CommandRequest.Build build, CommandRequest.Clean clean
    ) {
        return init.root() + lint.source() + build.target() + clean.scope();
    }

    /**
     * Routes the request shapes a project finishes with.
     *
     * @param format  the rewriting request
     * @param publish the sending request
     * @param report  the writing request
     * @param verify  the deciding request
     * @return what the four requests name
     */
    public String closing(
        CommandRequest.Format format, CommandRequest.Publish publish,
        CommandRequest.Report report, CommandRequest.Verify verify
    ) {
        return format.style() + publish.registry() + report.findings() + verify.rules();
    }

    /**
     * Routes a repeated run against what it locates.
     *
     * @param watch      the repeating request
     * @param repository the project the run reads
     * @param fallback   where the run reads when the name reaches nothing
     * @param result     what the request parsed to
     * @return what the repeated run reaches
     */
    public String repeated(
        CommandRequest.Watch watch, ProjectRepository repository,
        SafePath fallback, ParseResult result
    ) {
        return watch.trigger()
            + repository.locate(result).orElse(fallback).value()
            + result.name();
    }

    /**
     * Routes a request that has not been read yet.
     *
     * @param grammar the grammar the request is read with
     * @param output  the shape the run reports in
     * @param failure the failure a broken run carries
     * @param request the request to read
     * @return what the unread request reaches
     */
    public String unread(
        CommandGrammar grammar, OutputFormat output,
        BrokenRunException failure, CommandRequest request
    ) {
        return grammar.parse(request).name() + output.name() + failure.summary();
    }
}
