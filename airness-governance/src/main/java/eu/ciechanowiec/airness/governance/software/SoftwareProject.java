package eu.ciechanowiec.airness.governance.software;

/**
 * The project a report describes, as its root project file states it.
 *
 * @param name        the name
 * @param description the description, quoted word for word
 * @param version     the version
 * @param owner       the organization, or the people the project file names when it names no organization
 * @param email       the address adocent requires beside the owner
 */
public record SoftwareProject(String name, String description, String version, String owner, String email) {
}
