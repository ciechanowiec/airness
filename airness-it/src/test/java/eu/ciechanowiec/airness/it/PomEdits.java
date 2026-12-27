package eu.ciechanowiec.airness.it;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Edits of a fixture's project file, each placing what it adds where the pom element order requires it.
 */
@UtilityClass
public final class PomEdits {

    private static final Pattern PROJECT_VERSION = Pattern.compile(
        "(\\n {4}<version>[^<\\n]*</version>\\n(?: {4}<packaging>[^<\\n]*</packaging>\\n)?)"
    );
    private static final String PROPERTIES = "\n    <properties>";
    private static final String PROPERTIES_END = "\n    </properties>\n";
    private static final String PROJECT_END = "\n</project>";

    /**
     * Gives a project file metadata of its own, as a governed root pom and a module that inherits an Airness parent
     * directly must: its name, description, address, inception year, license and owner after the project's version or
     * packaging, and its source control after any modules, ahead of the properties.
     *
     * @param pom  the project file's text
     * @param name the project's name, which also names its address
     * @return the edited text
     * @throws IllegalArgumentException when the project has no version to place the metadata after, or no place for
     *                                  the source control
     */
    public static String ownMetadata(String pom, String name) {
        String address = "https://git.example.invalid/" + name;
        String block = "\n    <name>" + name + "</name>\n"
            + "    <description>The " + name + " fixture of the Airness integration suite.</description>\n"
            + "    <url>" + address + "</url>\n    <inceptionYear>2026</inceptionYear>\n\n"
            + "    <organization>\n        <name>Sample Organization</name>\n    </organization>\n\n"
            + "    <licenses>\n        <license>\n            <name>LicenseRef-Proprietary</name>\n"
            + "        </license>\n    </licenses>\n\n"
            + "    <developers>\n        <developer>\n            <name>Sample Organization</name>\n"
            + "        </developer>\n    </developers>\n";
        String scm = "    <scm>\n        <connection>scm:git:" + address + ".git</connection>\n"
            + "        <developerConnection>scm:git:" + address + ".git</developerConnection>\n"
            + "        <url>" + address + "</url>\n    </scm>\n\n";
        Matcher version = PROJECT_VERSION.matcher(pom);
        if (!version.find()) {
            throw new IllegalArgumentException("no project version to place the metadata after");
        }
        String described = pom.substring(0, version.end()) + block + pom.substring(version.end());
        if (described.contains(PROPERTIES)) {
            return described.replaceFirst(
                Pattern.quote(PROPERTIES), Matcher.quoteReplacement("\n" + scm + "    <properties>")
            );
        }
        if (described.contains(PROJECT_END)) {
            return described.replaceFirst(
                Pattern.quote(PROJECT_END), Matcher.quoteReplacement("\n\n" + scm + "</project>")
            );
        }
        throw new IllegalArgumentException("no place to put the source control");
    }

    /**
     * Declares a property at the end of the project's own properties block, so properties declared in the order the
     * pom first reads them keep the order the harness requires.
     *
     * @param pom   the project file's text
     * @param name  the property's name
     * @param value its value
     * @return the edited text
     * @throws IllegalArgumentException when the project has no properties block
     */
    public static String declareProperty(String pom, String name, String value) {
        if (!pom.contains(PROPERTIES_END)) {
            throw new IllegalArgumentException("no project properties block");
        }
        String line = "        <" + name + ">" + value + "</" + name + ">";
        return pom.replaceFirst(Pattern.quote(PROPERTIES_END), Matcher.quoteReplacement("\n" + line + PROPERTIES_END));
    }
}
