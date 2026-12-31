package eu.ciechanowiec.airness.maven.node.project;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.governance.version.NamedPackage;
import eu.ciechanowiec.airness.maven.FixtureGit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Every direct dependency of a declared project and of its workspace members is read with the version it installs,
 * and a package.json no declared project holds is passed over.
 */
class DeclaredPackagesTest {

    @TempDir
    private Path root;

    @Test
    void readsProjectsMembersAndCatalogs() {
        this.writeWorkspace();
        this.write("tools/package.json", "{ no json\n");
        this.write("fixture/package.json", "{\"dependencies\": {\"zod\": \"3.0.0\"}}\n");
        FixtureGit.run(this.root, "init", "--quiet");

        assertEquals(
            List.of(
                new NamedPackage("react-18", "18.3.1", "web/members/ui/package.json:3"),
                new NamedPackage("react", "19.2.0", "web/package.json:3"),
                new NamedPackage("zod", "4.1.0", "web/package.json:4"),
                new NamedPackage("clsx", "2.1.1", "web/package.json:5"),
                new NamedPackage("vitest", "5.1.2", "web/package.json:8"),
                new NamedPackage("fsevents", "2.3.3", "web/package.json:9")
            ),
            DeclaredPackages.in(this.root, List.of(this.root.resolve("web"), this.root.resolve("tools")))
        );
    }

    @Test
    void namesTheProjectsAndTheirMembersAsTheirManifestsDo() {
        this.write("web/pnpm-workspace.yaml", "packages:\n  - members/*\n");
        this.write("web/package.json", "{\"name\": \"@shop/web\"}\n");
        this.write("web/members/ui/package.json", "{\"name\": \"@shop/ui\"}\n");
        this.write("web/members/blank/package.json", "{\"name\": \" \"}\n");
        this.write("web/members/broken/package.json", "{ no json\n");
        this.write("web/fixture/package.json", "{\"name\": \"no-member\"}\n");
        FixtureGit.run(this.root, "init", "--quiet");

        assertEquals(
            Set.of("@shop/web", "@shop/ui"), DeclaredPackages.members(this.root, List.of(this.root.resolve("web")))
        );
    }

    // A workspace with a catalog, a second one, a member, and a directory that is none.
    private void writeWorkspace() {
        this.write(
            "web/pnpm-workspace.yaml", """
                packages:
                  - members/*
                catalog:
                  zod: 4.1.0
                catalogs:
                  default:
                    clsx: 2.1.1
                  next:
                    react: 19.2.0
                """
        );
        this.write(
            "web/package.json", """
                {
                  "dependencies": {
                    "react": "catalog:next",
                    "zod": "catalog:",
                    "clsx": "catalog:default",
                    "absent": "catalog:"
                  },
                  "devDependencies": { "vitest": "=5.1.2" },
                  "optionalDependencies": { "fsevents": "2.3.3" },
                  "peerDependencies": { "next": "16.0.0" }
                }
                """
        );
        this.write(
            "web/members/ui/package.json", """
                {
                  "dependencies": {
                    "react-18": "npm:react@18.3.1",
                    "web": "workspace:*",
                    "local": "link:../local"
                  }
                }
                """
        );
        this.write("web/other/package.json", "{\"dependencies\": {\"zod\": \"3.0.0\"}}\n");
    }

    @SneakyThrows
    private void write(String path, String text) {
        Path file = this.root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }
}
