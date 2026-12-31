package eu.ciechanowiec.airness.governance.software;

/**
 * A license or notice file that a component provides.
 *
 * @param reference the reference of the component
 * @param name      the name of the component
 * @param text      the content of the file
 */
public record LicenseFile(String reference, String name, String text) {

    /**
     * The content with line ends as every system writes them.
     *
     * @return the text without carriage returns and byte order marks
     */
    String normalized() {
        return this.text.replace("\r\n", "\n").replace('\r', '\n').replace("\uFEFF", "");
    }
}
