package eu.ciechanowiec.airness.maven.shipped;

import com.fasterxml.jackson.databind.node.ObjectNode;
import eu.ciechanowiec.airness.governance.notices.NoticeComponent;

/**
 * One third-party component a module's product ships: what the notices say about it, and the entry that locates it for
 * whatever reads the components file.
 *
 * @param notice   the component as the notices name it
 * @param location where the finished product's checks and the SBOM find it
 */
record ShippedComponent(NoticeComponent notice, ObjectNode location) {
}
