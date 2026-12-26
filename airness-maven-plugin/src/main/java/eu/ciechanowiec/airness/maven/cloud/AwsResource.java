package eu.ciechanowiec.airness.maven.cloud;

import java.util.Map;
import java.util.Optional;

/**
 * A kind of OpenTofu resource that names the version of an AWS service, and the attributes it names it in.
 *
 * <p>This is the one table that connects a resource to its engine. An instance of an Aurora cluster isn't in it,
 * because its version is the one of its cluster.
 *
 * @param version  the attribute that names the version
 * @param engine   the attribute that names the engine, empty for a service with one engine
 * @param standard the engine of a resource that names none, empty when it inherits the engine of another resource
 * @param engines  the engine behind each name the attribute takes
 */
record AwsResource(String version, String engine, String standard, Map<String, AwsEngine> engines) {

    private static final String ENGINE = "engine";
    private static final String ENGINE_VERSION = "engine_version";
    private static final String VERSION = "version";
    private static final String NONE = "";
    private static final Map<String, AwsEngine> DATABASES = Map.of(
        "postgres", AwsEngine.RDS_POSTGRESQL, "mysql", AwsEngine.RDS_MYSQL, "mariadb", AwsEngine.RDS_MARIADB,
        "aurora-postgresql", AwsEngine.AURORA_POSTGRESQL, "aurora-mysql", AwsEngine.AURORA_MYSQL
    );
    private static final Map<String, AwsEngine> CACHES = Map.of(
        "redis", AwsEngine.ELASTICACHE_REDIS, "valkey", AwsEngine.ELASTICACHE_VALKEY
    );
    private static final AwsResource DATABASE = new AwsResource(ENGINE_VERSION, ENGINE, NONE, DATABASES);
    private static final AwsResource CACHE = new AwsResource(ENGINE_VERSION, ENGINE, "redis", CACHES);
    private static final AwsResource KUBERNETES = new AwsResource(VERSION, NONE, NONE, Map.of(NONE, AwsEngine.EKS));
    private static final Map<String, AwsResource> TYPES = Map.of(
        "aws_db_instance", DATABASE, "aws_rds_cluster", DATABASE, "aws_rds_global_cluster", DATABASE,
        "aws_elasticache_cluster", CACHE, "aws_elasticache_replication_group", CACHE,
        "aws_elasticache_global_replication_group", CACHE,
        "aws_elasticache_serverless_cache", new AwsResource("major_engine_version", ENGINE, NONE, CACHES),
        "aws_eks_cluster", KUBERNETES, "aws_eks_node_group", KUBERNETES,
        "aws_lambda_function", new AwsResource("runtime", NONE, NONE, Map.of(NONE, AwsEngine.LAMBDA))
    );

    /**
     * Copies the engines, so the table cannot change after it was written.
     *
     * @param version  the attribute that names the version
     * @param engine   the attribute that names the engine
     * @param standard the engine of a resource that names none
     * @param engines  the engine behind each name
     */
    AwsResource {
        engines = Map.copyOf(engines);
    }

    /**
     * The row of a resource type.
     *
     * @param type the type, such as {@code aws_db_instance}
     * @return the row, empty for a resource that names no version Airness checks
     */
    static Optional<AwsResource> of(String type) {
        return Optional.ofNullable(TYPES.get(type));
    }

    /**
     * Whether a version that names only the major version is one AWS keeps current: RDS picks the minor version of an
     * instance itself when it may upgrade it, while ElastiCache wants the minor version named and the version of
     * Kubernetes has no shorter form.
     *
     * @param type the type of the resource
     * @return whether the resource takes the major version alone
     */
    static boolean majorAlone(String type) {
        return "aws_db_instance".equals(type);
    }
}
