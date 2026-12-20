package org.sample;

/**
 * A closed set of requests, laid out with its permitted records inside the sealed parent.
 */
public sealed interface CommandRequest {

    /**
     * Describes the request.
     *
     * @return the description
     */
    String description();

    /**
     * Starts a project.
     *
     * @param root what the request names
     */
    record Init(String root) implements CommandRequest {

        @Override
        public String description() {
            return "init";
        }
    }

    /**
     * Reads a source without changing it.
     *
     * @param source what the request names
     */
    record Lint(String source) implements CommandRequest {

        @Override
        public String description() {
            return "lint";
        }
    }

    /**
     * Produces the artifact.
     *
     * @param target what the request names
     */
    record Build(String target) implements CommandRequest {

        @Override
        public String description() {
            return "build";
        }
    }

    /**
     * Discards produced output.
     *
     * @param scope what the request names
     */
    record Clean(String scope) implements CommandRequest {

        @Override
        public String description() {
            return "clean";
        }
    }

    /**
     * Rewrites a source into its canonical shape.
     *
     * @param style what the request names
     */
    record Format(String style) implements CommandRequest {

        @Override
        public String description() {
            return "format";
        }
    }

    /**
     * Sends the artifact to a registry.
     *
     * @param registry what the request names
     */
    record Publish(String registry) implements CommandRequest {

        @Override
        public String description() {
            return "publish";
        }
    }

    /**
     * Writes the findings of a run.
     *
     * @param findings what the request names
     */
    record Report(String findings) implements CommandRequest {

        @Override
        public String description() {
            return "report";
        }
    }

    /**
     * Decides whether the project holds.
     *
     * @param rules what the request names
     */
    record Verify(String rules) implements CommandRequest {

        @Override
        public String description() {
            return "verify";
        }
    }

    /**
     * Repeats a run whenever a source changes.
     *
     * @param trigger what the request names
     */
    record Watch(String trigger) implements CommandRequest {

        @Override
        public String description() {
            return "watch";
        }
    }
}
