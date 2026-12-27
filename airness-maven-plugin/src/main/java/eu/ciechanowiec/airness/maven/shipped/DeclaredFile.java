package eu.ciechanowiec.airness.maven.shipped;

import eu.ciechanowiec.airness.governance.content.ProvenanceCheck;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;
import java.nio.file.Path;

/**
 * One file or embedded component a module ships whose provenance the module declares.
 *
 * @param name        what the notices name it by: a repository path, an address or the declaration's own name
 * @param declaration the declaration
 * @param origin      how it reaches the product
 * @param source      where the repository holds a committed file, or would hold the file of any other declaration
 */
public record DeclaredFile(String name, ProvenanceCheck.Declaration declaration, Origin origin, Path source) {

    /**
     * The file as the notices name it.
     *
     * @return the notice component
     */
    public NoticeComponent component() {
        return DeclaredFiles.component(this.name, this.declaration);
    }

    /**
     * The name the file has in the repository or in the build directory, whatever the notices name it by.
     *
     * @return the file name
     */
    String fileName() {
        return String.valueOf(this.declaration.file().getFileName());
    }

    /**
     * How a declared file reaches the product.
     */
    public enum Origin {

        /**
         * The repository holds the file.
         */
        COMMITTED,

        /**
         * The build downloads the file.
         */
        DOWNLOADED,

        /**
         * A dependency carries the component inside its archive.
         */
        EMBEDDED
    }
}
