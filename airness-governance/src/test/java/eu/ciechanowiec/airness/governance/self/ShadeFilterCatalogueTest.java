package eu.ciechanowiec.airness.governance.self;

import static org.junit.jupiter.api.Assertions.assertEquals;

import eu.ciechanowiec.airness.Justification;
import eu.ciechanowiec.airness.governance.ProjectFiles;
import eu.ciechanowiec.airness.governance.Xml;
import eu.ciechanowiec.airness.governance.artifact.ForeignFiles;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

/**
 * The first filter of the inherited shade configuration leaves out exactly the files the archive check refuses.
 *
 * <p>The filter is written in the root project file, where Maven reads it, and the names are written in
 * {@link ForeignFiles}, where the check reads them. A name added to one and not the other is a file the build strips
 * and the check never asks about, or one the check refuses and the build keeps putting back.
 */
@Justification(
    "A test of this repository itself, which reads it through the fixtures the root package shares with every area."
        + " It sits with the other self tests, so its only tie is that package."
)
@SuppressWarnings("ClassOnlyUsedInOnePackage")
class ShadeFilterCatalogueTest {

    @Test
    void excludesExactlyTheForeignFilesInTheirOrder() {
        Element shade = ProjectFiles.descendants(ProjectFiles.document(ProjectFiles.rootPom()), "plugin")
            .filter(plugin -> "maven-shade-plugin".equals(Xml.text(plugin, "artifactId").orElse("")))
            .findFirst().orElseThrow();
        Element foreign = ProjectFiles.descendants(shade, "filter").findFirst().orElseThrow();
        List<String> excludes = ProjectFiles.descendants(foreign, "exclude").map(Element::getTextContent)
            .map(String::strip).toList();
        assertEquals(ForeignFiles.excludes(), excludes);
    }
}
