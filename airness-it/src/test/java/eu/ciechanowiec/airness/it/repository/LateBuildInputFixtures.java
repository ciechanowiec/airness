package eu.ciechanowiec.airness.it.repository;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.RepositoryFixtures;
import lombok.experimental.UtilityClass;

/**
 * A consumer whose build registers an ignored resource directory only in a later phase, so the preflight at the start
 * of the build sees nothing and the check before the tests sees the newly registered input.
 */
@UtilityClass
final class LateBuildInputFixtures {

    private static final String LATE_INPUT = """
        Late registered resource
        """;

    private static final String INPUT_BUILD = """
            <build>
                <plugins>
                    <plugin>
                        <groupId>org.codehaus.mojo</groupId>
                        <artifactId>build-helper-maven-plugin</artifactId>
                        <executions>
                            <execution>
                                <id>register-input</id>
                                <phase>@PHASE@</phase>
                                <goals>
                                    <goal>@GOAL@</goal>
                                </goals>
                                <configuration>
                                    <resources>
                                        <resource>
                                            <directory>late/build</directory>
                                        </resource>
                                    </resources>
                                </configuration>
                            </execution>
                        </executions>
                    </plugin>
                </plugins>
            </build>
        """;

    /**
     * A fresh consumer that registers {@code late/build} as a resource directory in the given phase.
     *
     * @param scope the scope the resource belongs to, {@code main} or {@code test}, which names the consumer
     * @param phase the phase the registration runs in
     * @param goal  the build-helper goal that registers it
     * @return the consumer
     */
    static Consumer consumer(String scope, String phase, String goal) {
        return RepositoryFixtures.withInputBuild(
            Consumer.copy("late-build-inputs-" + scope).write("late/build/value.txt", LATE_INPUT),
            INPUT_BUILD.replace("@PHASE@", phase).replace("@GOAL@", goal)
        );
    }
}
