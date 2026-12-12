package eu.ciechanowiec.airness.governance.content;

import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A file a module's build downloads, and the path its provenance declaration is named after.
 *
 * @param url  the address the build downloads the file from, without the user information, query and fragment that
 *             may carry a credential, since the address is printed in findings and shipped in the product's notices
 * @param file the module's {@link ProvenanceCheck#DOWNLOADS downloads directory} joined with the downloaded file's
 *             name, beside which the declaration is the file of that name with the
 *             {@link ProvenanceCheck#SIDECAR sidecar suffix} appended
 */
public record Download(String url, Path file) {

    private static final Pattern QUERY = Pattern.compile("[?#]");
    private static final Pattern USER_INFORMATION = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*://)[^/@]*@");

    /**
     * Places the declaration of a downloaded file in the module that downloads it.
     *
     * @param module the module's base directory
     * @param url    the address the build downloads the file from
     * @param name   the name the build writes the file under
     * @return the download
     */
    public static Download of(Path module, String url, String name) {
        String address = QUERY.split(url, -1)[0];
        Path declared = module.resolve(ProvenanceCheck.DOWNLOADS).resolve(name);
        return new Download(USER_INFORMATION.matcher(address).replaceFirst("$1"), declared);
    }

    /**
     * The declaration the module commits for the file, when it is complete.
     *
     * @return the declaration, or empty when it is missing or lacks a copyright or a single license line
     */
    public Optional<ProvenanceCheck.Declaration> declaration() {
        return ProvenanceCheck.declaration(this.file);
    }
}
