package eu.ciechanowiec.airness.it.containers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.it.Consumer;
import eu.ciechanowiec.airness.it.Execution;
import eu.ciechanowiec.airness.it.Harness;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// The script that reads an image's files runs in the pinned scanner's container, whose tools it relies on, so it is
// proven there, over the files of a system laid out for it: runtimes that packages of Alpine, Debian and a distroless
// image own, runtimes a vendor's package or no package owns, hard links to either, a script named after a runtime, and
// a
// directory named like an option of tar.
@Tag("containers")
@ResourceLock("containers")
class ImageContentsTest {

    @Test
    void readsTheDeclaredLicensesAndTheRuntimesTheDistributionDoesNotPackage() {
        assertEquals(
            List.of(
                "declares\tcorretto-25\t25-r0\tGPL-2.0-only", "declares\tnodejs\t26.1-r0\tMIT AND ICU",
                "runtime\tjava\t/usr/lib/jvm/corretto/bin/java", "runtime\tjava\t/usr/lib/jvm/temurin/bin/java",
                "runtime\tnode\t/--to-command=true/node", "runtime\tnode\t/app/node",
                "runtime\tnode\t/linked/node", "runtime\tnode\t/opt/node/bin/node",
                "runtime\tnode\t/opt/nodesource/bin/node"
            ), Run.READ.lines().stream().sorted().toList(), Run.READ::toString
        );
    }

    /**
     * One reading of the laid out system, run once, when the first test reaches it.
     */
    private static final class Run {

        private static final String LAYOUT
            = """
                set -eu
                mkdir -p /root/system/lib/apk/db /root/system/var/lib/dpkg/info /root/system/var/lib/dpkg/status.d
                cd /root/system
                for file in usr/bin/node usr/lib/jvm/open/bin/java opt/distroless/bin/java \
                    usr/lib/jvm/corretto/bin/java usr/lib/jvm/temurin/bin/java opt/nodesource/bin/node \
                    opt/node/bin/node app/node "--to-command=true/node"; do
                    mkdir -p -- "$(dirname -- "$file")"
                    cp /bin/busybox "./$file"
                done
                mkdir -p root/store linked
                cp /bin/busybox root/store/cd-exec
                ln root/store/cd-exec linked/node
                ln usr/bin/node linked/java
                mkdir -p scripts/bin
                printf '#!/bin/sh\\n' > scripts/bin/node
                chmod 755 scripts/bin/node
                printf 'P:nodejs\\nV:26.1-r0\\nL:MIT AND ICU\\no:nodejs\\nF:usr/bin\\nR:node\\n\\n' \
                    > lib/apk/db/installed
                printf 'P:corretto-25\\nV:25-r0\\nL:GPL-2.0-only\\no:corretto-25\\n' >> lib/apk/db/installed
                printf 'F:usr/lib/jvm/corretto/bin\\nR:java\\n\\n' >> lib/apk/db/installed
                printf 'Package: openjdk-25-jre-headless\\nSource: openjdk-25\\nVersion: 25.0.5+9-1\\n\\n' \
                    > var/lib/dpkg/status
                printf 'Package: temurin-25-jre\\nVersion: 25.0.5.0.0+9\\n\\n' >> var/lib/dpkg/status
                printf 'Package: nodejs\\nVersion: 26.8.2-1nodesource1\\n\\n' >> var/lib/dpkg/status
                printf '/usr/lib/jvm/open/bin/java\\n' > var/lib/dpkg/info/openjdk-25-jre-headless:arm64.list
                printf '/usr/lib/jvm/temurin/bin/java\\n' > var/lib/dpkg/info/temurin-25-jre.list
                printf '/opt/nodesource/bin/node\\n' > var/lib/dpkg/info/nodejs.list
                printf 'Package: openjdk-21-jre-headless\\nSource: openjdk-21\\nVersion: 21.0.13+8-1\\n' \
                    > var/lib/dpkg/status.d/openjdk-21-jre-headless
                printf '0123456789abcdef  opt/distroless/bin/java\\n' \
                    > var/lib/dpkg/status.d/openjdk-21-jre-headless.md5sums
                tar -cf /root/system.tar -- root usr app lib linked opt scripts var --to-command=true
                exec sh -c "$1" < /root/system.tar
                """;
        private static final Pattern SCANNER = Pattern.compile("(?<=<trivy[.]image>)[^<]+");
        private static final Execution READ = Consumer.empty("image-contents").run(
            "image_contents", List.of(
                "docker", "run", "--rm", "--network", "none", "--cap-drop=ALL", "--entrypoint", "sh", scanner(), "-c",
                LAYOUT, "sh", script()
            )
        );

        @SneakyThrows
        private static String scanner() {
            return SCANNER.matcher(Files.readString(Harness.repository().resolve("pom.xml"))).results()
                .map(MatchResult::group).findFirst().orElseThrow();
        }

        @SneakyThrows
        private static String script() {
            return Files.readString(
                Harness.repository().resolve(
                    "airness-maven-plugin/src/main/resources/eu/ciechanowiec/airness/image/image-contents.sh"
                )
            );
        }
    }
}
