package eu.ciechanowiec.airness.maven.cloud;

import eu.ciechanowiec.airness.governance.version.DataStore;
import java.util.Optional;

/**
 * An engine or a runtime AWS runs in versions it ends the support of, and where endoflife.date lists its dates.
 */
enum AwsEngine {

    /**
     * RDS for PostgreSQL.
     */
    RDS_POSTGRESQL("Amazon RDS for PostgreSQL", "amazon-rds-postgresql"),

    /**
     * RDS for MySQL.
     */
    RDS_MYSQL("Amazon RDS for MySQL", "amazon-rds-mysql"),

    /**
     * RDS for MariaDB.
     */
    RDS_MARIADB("Amazon RDS for MariaDB", "amazon-rds-mariadb"),

    /**
     * Aurora PostgreSQL.
     */
    AURORA_POSTGRESQL("Amazon Aurora PostgreSQL", "amazon-aurora-postgresql"),

    /**
     * Aurora MySQL, which is listed by its own version, such as 3, beside the version of MySQL it is compatible with.
     */
    AURORA_MYSQL("Amazon Aurora MySQL", "amazon-aurora-mysql"),

    /**
     * ElastiCache for Redis OSS.
     */
    ELASTICACHE_REDIS("Amazon ElastiCache for Redis OSS", "amazon-elasticache-redis"),

    /**
     * ElastiCache for Valkey, whose dates endoflife.date doesn't list, so the dates of Valkey itself stand in.
     */
    ELASTICACHE_VALKEY("Amazon ElastiCache for Valkey", "valkey"),

    /**
     * The Kubernetes of EKS.
     */
    EKS("Amazon EKS", "amazon-eks"),

    /**
     * The runtimes of Lambda.
     */
    LAMBDA("AWS Lambda", "aws-lambda");

    private final String title;
    private final String listing;

    AwsEngine(String title, String listing) {
        this.title = title;
        this.listing = listing;
    }

    /**
     * The name AWS gives the service.
     *
     * @return the name, as a message prints it
     */
    String title() {
        return this.title;
    }

    /**
     * The name endoflife.date lists the engine under.
     *
     * @return the last part of the listing's address
     */
    String listing() {
        return this.listing;
    }

    /**
     * The fields of a listing that hold the end of standard support: the one of security support, or for a Lambda
     * runtime the one of active support, since AWS stops patching a runtime at its deprecation and lists the later
     * day it refuses updates as the end of its life.
     *
     * @return the field's name without its {@code is} prefix or {@code From} suffix
     */
    String support() {
        return this == LAMBDA ? "eoas" : "eol";
    }

    /**
     * Whether the listing describes what AWS offers, rather than the product AWS builds its service from.
     *
     * @return whether a version of the listing can be asked for
     */
    boolean offered() {
        return this != ELASTICACHE_VALKEY;
    }

    /**
     * The product a container image runs the same engine of.
     *
     * @return the product, empty for Kubernetes and the runtimes of Lambda
     */
    Optional<DataStore> product() {
        return switch (this) {
            case RDS_POSTGRESQL, AURORA_POSTGRESQL -> Optional.of(DataStore.POSTGRESQL);
            case RDS_MYSQL, AURORA_MYSQL -> Optional.of(DataStore.MYSQL);
            case RDS_MARIADB -> Optional.of(DataStore.MARIADB);
            case ELASTICACHE_REDIS -> Optional.of(DataStore.REDIS);
            case ELASTICACHE_VALKEY -> Optional.of(DataStore.VALKEY);
            case EKS, LAMBDA -> Optional.empty();
        };
    }
}
