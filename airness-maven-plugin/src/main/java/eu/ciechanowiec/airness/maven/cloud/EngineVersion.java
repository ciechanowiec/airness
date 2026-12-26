package eu.ciechanowiec.airness.maven.cloud;

/**
 * The version of an AWS service one resource names.
 *
 * @param engine     the engine
 * @param version    the version as the configuration names it
 * @param location   the root module and the address of the resource in it
 * @param majorAlone whether AWS would pick the minor version, so the configuration names the major version alone
 */
record EngineVersion(AwsEngine engine, String version, String location, boolean majorAlone) {

    private static final String AURORA = "mysql_aurora.";

    /**
     * The version under the name endoflife.date lists it by. Aurora MySQL is listed by its own version, which follows
     * the version of MySQL in {@code 8.0.mysql_aurora.3.08.0} and is implied by {@code 8.0} alone.
     *
     * @return the name to look up
     */
    String listed() {
        if (this.engine != AwsEngine.AURORA_MYSQL) {
            return this.version;
        }
        int own = this.version.indexOf(AURORA);
        return own < 0 ? implied(this.version) : this.version.substring(own + AURORA.length());
    }

    private static String implied(String version) {
        return switch (version) {
            case "8.0" -> "3";
            case "5.7" -> "2";
            default -> version;
        };
    }
}
