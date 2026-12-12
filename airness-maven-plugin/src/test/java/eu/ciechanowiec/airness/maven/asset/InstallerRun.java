package eu.ciechanowiec.airness.maven.asset;

/**
 * One run of a command the toolchain fixture started.
 *
 * @param status its exit status
 * @param output what it printed on its standard output
 * @param error  what it printed on its standard error
 */
record InstallerRun(int status, String output, String error) {
}
