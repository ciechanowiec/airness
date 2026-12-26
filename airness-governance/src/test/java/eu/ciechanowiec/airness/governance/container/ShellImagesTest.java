package eu.ciechanowiec.airness.governance.container;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.Located;
import eu.ciechanowiec.airness.governance.container.ShellImages.CommandImage;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

/**
 * A command that pulls an image names it, whatever options stand before it, and text that only writes about one,
 * an image the script builds, and one a caller decides are passed over.
 */
class ShellImagesTest {

    private static final String POSTGRES = "postgres:18-alpine";

    private static List<String> references(String script) {
        return ShellImages.in(script).stream().map(image -> image.value().reference()).toList();
    }

    @Test
    void readsTheImageOfEverySpellingOfACommand() {
        assertEquals(
            List.of(),
            Stream.of(
                "docker run postgres:18-alpine", "docker run --rm -it postgres:18-alpine psql",
                "docker run --rm -i -t postgres:18-alpine psql", "docker run -t postgres:18-alpine",
                "docker \\\n  run --replace -p 5432:5432 postgres:18-alpine",
                "docker run -e \"A=1 \\\n 2\" postgres:18-alpine",
                "docker run -d --name db -e POSTGRES_DB=app -p 5432:5432 postgres:18-alpine",
                "docker run --name=db -p5432:5432 --env POSTGRES_DB=app postgres:18-alpine",
                "docker run -itv \"$PWD:/work\" --workdir /work postgres:18-alpine",
                "docker run -v $(pwd):/work -e A='b c' \"postgres:18-alpine\"",
                "docker container run --init postgres:18-alpine", "docker image pull --quiet postgres:18-alpine",
                "docker create --read-only postgres:18-alpine", "podman pull --platform linux/amd64 postgres:18-alpine",
                "nerdctl run postgres:18-alpine", "if ! docker pull postgres:18-alpine; then exit 1; fi",
                "id=$(docker run --detach postgres:18-alpine)",
                "true && docker run \\\n  --rm \\\n  postgres:18-alpine",
                "sh -c \"docker run postgres:18-alpine\"", "      - run: docker run postgres:18-alpine",
                "      - run: 'docker run postgres:18-alpine'", "devcontainer exec docker pull postgres:18-alpine"
            ).filter(written -> !references(written).equals(List.of(POSTGRES))).toList(),
            "each of these is read otherwise"
        );
    }

    @Test
    void resolvesAVariableTheScriptGivesOneValue() {
        assertEquals(
            List.of(),
            Stream.of(
                "IMAGE=postgres:18-alpine\ndocker run \"$IMAGE\"",
                "readonly IMAGE='postgres:18-alpine'\ndocker run ${IMAGE}",
                "export TAG=\"18-alpine\" # the database\ndocker run postgres:$TAG",
                "IMAGE=\"${IMAGE:-postgres:18-alpine}\"\ndocker run \"$IMAGE\"",
                "docker run \"${IMAGE:-postgres:18-alpine}\"",
                "IMAGE=postgres:18-alpine\nIMAGE=postgres:18-alpine\ndocker run $IMAGE"
            ).filter(written -> !references(written).equals(List.of(POSTGRES))).toList(),
            "each of these is read otherwise"
        );
    }

    @Test
    void passesOverWhatNamesNoImageThatIsPulled() {
        assertEquals(
            List.of(),
            Stream.of(
                "# docker run postgres:18-alpine", "true # docker run postgres:18-alpine",
                "echo \"run docker pull postgres:18-alpine first\"", "printf '%s' docker run postgres:18-alpine",
                "log 'start it with docker run postgres:18-alpine'", "docker run \"$1\"", "docker run postgres:$TAG",
                "IMAGE=postgres:17\nIMAGE=postgres:18\ndocker run $IMAGE", "IMAGE=$1\ndocker run $IMAGE",
                "docker run postgres", "docker build -t app:dev .\ndocker run app:dev",
                "docker buildx build -tapp:dev .\ndocker run app:dev",
                "IMAGE=app:dev\ndocker build --tag=\"$IMAGE\" .\ndocker run \"$IMAGE\"",
                "docker compose run postgres:18-alpine", "docker ps", "docker run --rm", "psql -h postgres:5432"
            ).filter(written -> !references(written).equals(List.of())).toList(),
            "each of these is read otherwise"
        );
    }

    @Test
    void namesTheLineEachCommandStartsOn() {
        String script = """
            #!/bin/sh
            docker run \\
              --rm \\
              ghcr.io/example/tool:1.2.3@sha256:%s
            docker pull localhost:5000/tool:1.2.4 && docker pull valkey/valkey:9.0
            """.formatted("a".repeat(64));
        assertEquals(
            List.of(
                new Located<>(2, new CommandImage("ghcr.io/example/tool:1.2.3@sha256:" + "a".repeat(64), false)),
                new Located<>(5, new CommandImage("localhost:5000/tool:1.2.4", true)),
                new Located<>(5, new CommandImage("valkey/valkey:9.0", true))
            ),
            ShellImages.in(script)
        );
    }

    // The stack of a thread on Linux is a megabyte, and a matcher that recurses spends it on a few thousand characters.
    @Test
    @SneakyThrows
    void readsALongStringOnASmallStack() {
        String open = "- run: \"docker pull postgres:18-alpine\"\n" + "name: a line without a quote\n".repeat(20_000);
        String carried = "docker run " + "\\\n ".repeat(20_000) + "postgres:18-alpine sh -c \"" + "x".repeat(500_000)
            + '"';
        List<List<String>> read = new CopyOnWriteArrayList<>();
        Thread thread = new Thread(
            null, () -> List.of(open, carried).forEach(script -> read.add(references(script))), "small-stack", 256
                * 1024
        );
        thread.start();
        thread.join();
        assertEquals(List.of(List.of(POSTGRES), List.of(POSTGRES)), read);
    }
}
