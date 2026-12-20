package eu.ciechanowiec.airness.it;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * An application the {@code airness:new} goal made from a starter, in a directory of its own under the run's starters
 * home, and what it held right after the goal: the first lockfile, the managed files, the files every starter shares
 * and its history. Every starter promises the same, so a starter's cases read these, and a stack's cases name what the
 * stack adds.
 *
 * <p>The goal commits the application it makes, and a CI runner configures no Git identity, so every build here sets
 * the fixture identity.
 */
final class StarterApplication {

    /**
     * The minutes a case that reaches a starter's Extended verification may take: the first case to reach it waits for
     * the goal and for an Extended build with every scanner, the browser sweep and the image gate.
     */
    static final long VERIFICATION_MINUTES = 60;

    /**
     * The organization every request names.
     */
    static final String ORGANIZATION = "-Dairness.organization=Sample Organization";

    /**
     * The repository host every request names, followed by the artifact.
     */
    static final String URL = "-Dairness.url=https://git.example.invalid/";

    private static final String HOME = "starters";
    private static final Map<String, String> IDENTITY = Map.of(
        "GIT_AUTHOR_NAME", "Fixture", "GIT_AUTHOR_EMAIL", "fixture@example.invalid",
        "GIT_COMMITTER_NAME", "Fixture", "GIT_COMMITTER_EMAIL", "fixture@example.invalid"
    );

    private final String starter;
    private final String artifact;
    private final Execution made;
    private final Consumer application;
    private final Contents contents;
    private final History history;

    private StarterApplication(String starter, String artifact, Execution made) {
        this.starter = starter;
        this.artifact = artifact;
        this.made = made;
        this.application = Consumer.empty(HOME + "/" + artifact);
        this.contents = new Contents(
            this.application.read("pnpm-lock.yaml"), this.application.read(".airness/agent-guide.md"),
            this.application.read(".claude/skills/guideline-review/SKILL.md")
        );
        this.history = new History(
            this.git("commits", "rev-list", "--count", "HEAD"), this.git("changes", "status", "--porcelain"),
            this.git("body", "log", "-1", "--format=%b")
        );
    }

    /**
     * Makes an application from a starter, under the execution id {@code starter_new_<starter>}.
     *
     * @param starter   the starter
     * @param artifact  the artifact of the application, which names its directory and its repository
     * @param arguments further arguments of the goal
     * @return the application, as it was right after the goal
     */
    static StarterApplication make(String starter, String artifact, String... arguments) {
        List<String> request = Stream.concat(
            Stream.of("-Dairness.starter=" + starter, "-Dairness.artifactId=" + artifact, ORGANIZATION, URL + artifact),
            Stream.of(arguments)
        ).toList();
        Execution made = request("starter_new_" + id(starter), request.toArray(String[]::new));
        return new StarterApplication(starter, artifact, made);
    }

    /**
     * Runs the {@code airness:new} goal of the harness under test in the starters home.
     *
     * @param id        the name the execution's log is written under, unique within the run
     * @param arguments the arguments of the goal
     * @return the finished goal
     */
    static Execution request(String id, String... arguments) {
        String goal = "eu.ciechanowiec:airness-maven-plugin:" + Harness.version() + ":new";
        String[] command = Stream.concat(Stream.of(goal), Stream.of(arguments)).toArray(String[]::new);
        return EnvironmentBuilds.maven(Consumer.empty(HOME), id, IDENTITY, command);
    }

    /**
     * Holds the application to the strictest verification of the harness that made it, Extended, which Default is a
     * subset of, under the execution id {@code starter_verify_<starter>}. Each call builds anew.
     *
     * @return the finished build
     */
    Execution verify() {
        return EnvironmentBuilds.maven(
            this.application, "starter_verify_" + id(this.starter), IDENTITY, "clean", "verify", "-Pextended"
        );
    }

    /**
     * The artifact of the application, which names its directory.
     *
     * @return the artifact
     */
    String artifact() {
        return this.artifact;
    }

    /**
     * The goal that made the application.
     *
     * @return the finished goal
     */
    Execution made() {
        return this.made;
    }

    /**
     * The application's directory.
     *
     * @return the application
     */
    Consumer application() {
        return this.application;
    }

    /**
     * Whether the first lockfile resolved an npm package of the harness at the version under test.
     *
     * @param npmPackage the package, such as {@code @airness/node}
     * @return whether a line of the lockfile names the package at that version
     */
    boolean lockfileResolves(String npmPackage) {
        return ConsumerSteps.anyLineMatches(this.contents.lockfile(), "'" + npmPackage + "@" + Harness.version() + "'");
    }

    /**
     * Whether {@code assets-init} wrote the managed files of the harness, its agent guide among them.
     *
     * @return whether the agent guide names Airness
     */
    boolean holdsTheManagedFiles() {
        return ConsumerSteps.anyLineMatches(this.contents.guide(), "Airness");
    }

    /**
     * Whether the goal wrote the files every starter shares, the guideline review skill among them.
     *
     * @return whether the skill names itself
     */
    boolean holdsTheSharedFiles() {
        return ConsumerSteps.anyLineMatches(this.contents.skill(), "name: guideline-review");
    }

    /**
     * Whether the application was one commit with nothing left uncommitted.
     *
     * @return whether Git counted one commit and reported no change
     */
    boolean isOneCommitWithNothingLeft() {
        Execution commits = this.history.commits();
        Execution changes = this.history.changes();
        return commits.status() == 0 && List.of("1").equals(commits.lines()) && changes.status() == 0
            && changes.lines().stream().allMatch(String::isEmpty);
    }

    /**
     * Whether the first commit has a body, which says why the application was made.
     *
     * @return whether the body holds any text
     */
    boolean firstCommitSaysWhy() {
        Execution body = this.history.body();
        return body.status() == 0 && body.lines().stream().anyMatch(line -> !line.isEmpty());
    }

    /**
     * Names the application's history as Git reported it right after the goal, which is what a failed assertion on it
     * shows.
     *
     * @return the description
     */
    String history() {
        return Stream.of(this.history.commits(), this.history.changes(), this.history.body()).map(Execution::toString)
            .collect(Collectors.joining(System.lineSeparator()));
    }

    private Execution git(String what, String... arguments) {
        return this.application.run(
            "starter_" + what + "_" + id(this.starter), Stream.concat(Stream.of("git"), Stream.of(arguments)).toList()
        );
    }

    private static String id(String starter) {
        return starter.replaceAll("[^a-z0-9]", "_");
    }

    /**
     * The files the goal wrote that every starter promises, as they were right after the goal.
     *
     * @param lockfile the first lockfile
     * @param guide    the agent guide of the managed files
     * @param skill    the guideline review skill every starter shares
     */
    private record Contents(Optional<String> lockfile, Optional<String> guide, Optional<String> skill) {
    }

    /**
     * What Git reported of the application right after the goal.
     *
     * @param commits the count of the commits
     * @param changes the changes left uncommitted
     * @param body    the body of the first commit
     */
    private record History(Execution commits, Execution changes, Execution body) {
    }
}
