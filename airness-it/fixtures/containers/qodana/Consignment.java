package org.sample;

/**
 * A consignment that carries eight values of its own, which is more state than one class may hold.
 */
public final class Consignment {

    private final String name;

    private final String version;

    private final String vendor;

    private final String licence;

    private final String home;

    private final String source;

    private final String issues;

    private final String checksum;

    /**
     * Records what was consigned.
     *
     * @param name     what it is called
     * @param version  which release it is
     * @param vendor   who published it
     * @param licence  what it is published under
     * @param home     where it is described
     * @param source   where it is written
     * @param issues   where it is reported
     * @param checksum what it hashes to
     */
    public Consignment(
        String name,
        String version,
        String vendor,
        String licence,
        String home,
        String source,
        String issues,
        String checksum
    ) {
        this.name = name;
        this.version = version;
        this.vendor = vendor;
        this.licence = licence;
        this.home = home;
        this.source = source;
        this.issues = issues;
        this.checksum = checksum;
    }

    /**
     * Answers the consignment as one line.
     *
     * @return every value it carries, in order
     */
    public String line() {
        return String.join(
            " ",
            this.name,
            this.version,
            this.vendor,
            this.licence,
            this.home,
            this.source,
            this.issues,
            this.checksum
        );
    }
}
