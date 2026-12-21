package eu.ciechanowiec.airness.governance.bytecode;

import java.util.List;
import java.util.Optional;

/**
 * One finding of the project structure check, with the declarations whose suppression sets it aside.
 *
 * @param rule    the rule it breaks
 * @param holders the internal names of the classes whose declaration, or the declaration of a class around it, may
 *                carry the suppression
 * @param member  the method whose declaration may carry the suppression too, when the finding is about a method
 * @param message what is wrong and where, as the report prints it
 */
record StructureFinding(StructureRule rule, List<String> holders, Optional<MemberKey> member, String message) {

    StructureFinding {
        holders = List.copyOf(holders);
    }

    /**
     * A finding about a class.
     *
     * @param rule    the rule it breaks
     * @param holder  the internal name of the class
     * @param message what is wrong
     * @return the finding
     */
    static StructureFinding of(StructureRule rule, String holder, String message) {
        return new StructureFinding(rule, List.of(holder), Optional.empty(), message);
    }

    /**
     * A finding about a method or a field.
     *
     * @param rule    the rule it breaks
     * @param member  the method or field, owned by the class that declares it
     * @param message what is wrong
     * @return the finding
     */
    static StructureFinding of(StructureRule rule, MemberKey member, String message) {
        return new StructureFinding(rule, List.of(member.owner()), Optional.of(member), message);
    }
}
