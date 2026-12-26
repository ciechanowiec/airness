package eu.ciechanowiec.airness.maven.cloud;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The versions are read from the configuration as {@code tofu show -config -json} prints it: written out, through the
 * variables of a called module and through defaults, and a value only a deployment knows is listed as unread.
 */
class ConfiguredEnginesTest {

    private static final ModuleSources NONE = new ModuleSources(Map.of());
    private static final Path LIVE = Path.of("infra/live");
    private static final String INSTANCE = "aws_db_instance";
    private static final String POSTGRES = "postgres";
    private static final String MAJOR = "\"engine_version\": {\"constant_value\": \"18\"}";

    @SneakyThrows
    private static ConfiguredEngines read(Path module, String root, Set<String> set, ModuleSources sources) {
        JsonNode configuration = new ObjectMapper().readTree("{\"root_module\": " + root + "}");
        return ConfiguredEngines.read(module, configuration, set, sources);
    }

    private static ConfiguredEngines resources(String... resources) {
        return read(LIVE, "{\"resources\": [" + String.join(",", resources) + "]}", Set.of(), NONE);
    }

    private static String resource(String type, String expressions) {
        return "{\"address\": \"%s.main\", \"mode\": \"managed\", \"type\": \"%s\", \"expressions\": {%s}}"
            .formatted(type, type, expressions);
    }

    private static String engine(String engine, String version) {
        return "\"engine\": {\"constant_value\": \"%s\"}, \"engine_version\": {\"constant_value\": \"%s\"}"
            .formatted(engine, version);
    }

    private static List<String> named(ConfiguredEngines services) {
        return services.versions().stream().map(version -> version.engine() + " " + version.version()).toList();
    }

    @Test
    void readsEveryKindOfResource() {
        ConfiguredEngines services = resources(
            resource(INSTANCE, engine(POSTGRES, "18")),
            resource("aws_rds_cluster", engine("aurora-postgresql", "18.4")),
            resource("aws_rds_global_cluster", engine("aurora-mysql", "8.0.mysql_aurora.3.08.0")),
            resource("aws_elasticache_replication_group", engine("valkey", "9.0")),
            resource("aws_elasticache_cluster", "\"engine_version\": {\"constant_value\": \"7.1\"}"),
            resource(
                "aws_elasticache_serverless_cache",
                "\"engine\": {\"constant_value\": \"valkey\"}, \"major_engine_version\": {\"constant_value\": \"9\"}"
            ),
            resource("aws_eks_cluster", "\"version\": {\"constant_value\": \"1.37\"}"),
            resource("aws_eks_node_group", "\"version\": {\"constant_value\": 1.36}"),
            resource("aws_lambda_function", "\"runtime\": {\"constant_value\": \"nodejs26.x\"}"),
            resource("aws_lambda_function", "\"runtime\": {\"constant_value\": \"provided.al2023\"}"),
            resource("aws_lambda_function", "\"package_type\": {\"constant_value\": \"Image\"}"),
            resource("aws_s3_bucket", "\"version\": {\"constant_value\": \"1\"}")
        );
        assertAll(
            () -> assertEquals(
                List.of(
                    "RDS_POSTGRESQL 18", "AURORA_POSTGRESQL 18.4", "AURORA_MYSQL 8.0.mysql_aurora.3.08.0",
                    "ELASTICACHE_VALKEY 9.0", "ELASTICACHE_REDIS 7.1", "ELASTICACHE_VALKEY 9", "EKS 1.37", "EKS 1.36",
                    "LAMBDA nodejs26.x", "LAMBDA provided.al2023"
                ),
                named(services)
            ),
            () -> assertEquals(List.of(), services.unread()),
            () -> assertEquals("infra/live: aws_db_instance.main", services.versions().getFirst().location())
        );
    }

    // A root module that calls three modules, each with the same database: one is given its version, one leaves both to
    // the module it calls, and one is given what only a deployment knows.
    private static String calling() {
        String database = resource(
            INSTANCE,
            "\"engine\": {\"references\": [\"var.engine\"]}, \"engine_version\": {\"references\": [\"var.release\"]}"
        );
        return """
            {
              "variables": {"postgres": {"default": "17.4"}, "late": {}},
              "module_calls": {
                "given": {
                  "expressions": {"release": {"references": ["var.postgres"]}},
                  "module": {"resources": [%1$s], "variables": {"engine": {"default": "postgres"}, "release": {}}}
                },
                "standard": {
                  "module": {
                    "module_calls": {
                      "inner": {
                        "expressions": {"engine": {"constant_value": "mysql"}},
                        "module": {"resources": [%1$s], "variables": {"release": {"default": "8.4"}}}
                      }
                    }
                  }
                },
                "late": {
                  "expressions": {"release": {"references": ["var.late"]}},
                  "module": {"resources": [%1$s], "variables": {"engine": {"default": "postgres"}, "release": {}}}
                }
              }
            }
            """.formatted(database);
    }

    @Test
    void followsVariablesThroughTheModulesThatAreCalled() {
        String root = calling();
        List<String> called = List.of("engine = var.engine\nengine_version = \"${var.release}\" # the release\n");
        ModuleSources sources = new ModuleSources(
            Map.of(
                "", List.of("  release = var.postgres\n", "  release = var.late\n"), "given", called,
                "standard.inner", called, "late", called
            )
        );
        ConfiguredEngines services = read(Path.of(""), root, Set.of(), sources);
        assertAll(
            () -> assertEquals(
                List.of(
                    new EngineVersion(
                        AwsEngine.RDS_POSTGRESQL, "17.4", "module.given.aws_db_instance.main", true
                    ),
                    new EngineVersion(
                        AwsEngine.RDS_MYSQL, "8.4", "module.standard.module.inner.aws_db_instance.main", true
                    )
                ),
                services.versions()
            ),
            () -> assertEquals(List.of("module.late.aws_db_instance.main: engine_version"), services.unread()),
            () -> assertEquals(
                List.of("RDS_MYSQL 8.4"), named(read(Path.of(""), root, Set.of(POSTGRES), sources)),
                "a variables file OpenTofu reads by itself replaces the default"
            )
        );
    }

    @Test
    void listsWhatOnlyADeploymentKnows() {
        String version = "\"engine\": {\"constant_value\": \"postgres\"}, \"engine_version\": {\"references\": [%s]}";
        String root = "{\"variables\": {\"prod\": {\"default\": true}, \"none\": {\"default\": null}}, \"resources\": ["
            + String.join(
                ",", resource(INSTANCE, version.formatted("\"local.postgres\"")),
                resource(INSTANCE, version.formatted("\"var.prod\"")),
                resource(INSTANCE, version.formatted("\"var.none\"")),
                resource(INSTANCE, version.formatted("\"var.major\", \"var.minor\"")),
                resource(INSTANCE, "\"engine\": {\"references\": [\"local.engine\"]}, " + MAJOR),
                resource(INSTANCE, engine("oracle-ee", "19")), resource(INSTANCE, MAJOR)
            ) + "]}";
        ConfiguredEngines services = read(
            LIVE, root, Set.of(),
            new ModuleSources(Map.of("", List.of("engine_version = var.prod\nengine_version = var.none\n")))
        );
        assertAll(
            () -> assertEquals(List.of(), services.versions()),
            () -> assertEquals(7, services.unread().size(), services.unread()::toString)
        );
    }

    @Test
    void asksForTheMajorVersionAloneOnlyWhereRdsUpgradesTheMinorOne() {
        String upgrades = ", \"auto_minor_version_upgrade\": ";
        ConfiguredEngines services = resources(
            resource(INSTANCE, engine(POSTGRES, "18.4")),
            resource(INSTANCE, engine(POSTGRES, "18.4") + upgrades + "{\"constant_value\": true}"),
            resource(INSTANCE, engine(POSTGRES, "18.4") + upgrades + "{\"constant_value\": false}"),
            resource(INSTANCE, engine(POSTGRES, "18.4") + upgrades + "{\"references\": [\"local.up\"]}"),
            resource("aws_rds_cluster", engine("aurora-postgresql", "18.4"))
        );
        assertEquals(
            List.of(true, true, false, false, false),
            services.versions().stream().map(EngineVersion::majorAlone).toList()
        );
    }

    @Test
    @SneakyThrows
    void readsTheVariablesOfTheFilesOpentofuReadsByItself(@TempDir Path root) {
        Path child = Files.createDirectory(root.resolve("child"));
        List<Path> files = List.of(
            Files.writeString(root.resolve("terraform.tfvars"), "postgres = \"17\"\n# valkey = \"8\"\n"),
            Files.writeString(root.resolve("prod.auto.tfvars.json"), "{\"mysql\": \"8.4\"}\n"),
            Files.writeString(root.resolve("stage.tfvars"), "mariadb = \"11.8\"\n"),
            Files.writeString(child.resolve("terraform.tfvars"), "redis = \"7\"\n")
        );
        assertEquals(Set.of(POSTGRES, "mysql"), ConfiguredEngines.assignedVariables(root, files));
    }
}
