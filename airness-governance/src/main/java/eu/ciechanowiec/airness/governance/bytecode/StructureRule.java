package eu.ciechanowiec.airness.governance.bytecode;

/**
 * The rules of the project structure check, each with the identifier a {@link SuppressWarnings} names to set one of
 * its findings aside.
 */
enum StructureRule {

    /**
     * A class that only the classes of one other package use, and that uses nothing of its own package.
     */
    CLASS_PLACEMENT(
        "AirnessClassLivesWithItsUsers",
        "Classes only one other package uses, and that use nothing of their own package, belong in that package"
    ),

    /**
     * A method whose every caller drops what it returns.
     */
    RETURN_VALUE(
        "AirnessReturnValueIsRead",
        "Methods whose every caller drops the value they return, which should then return nothing"
    ),

    /**
     * A method of a class that only one class nested in it calls.
     */
    NESTED_CALLER(
        "AirnessMethodLivesWithItsCaller",
        "Methods only one class nested in their own calls, which belong in that nested class"
    ),

    /**
     * A parameter that receives the same constant from every call.
     */
    PARAMETER_VALUE(
        "AirnessParameterVaries",
        "Parameters that receive the same constant from every call, which the method should state itself"
    ),

    /**
     * A package that holds nothing but exceptions.
     */
    EXCEPTION_PACKAGE(
        "AirnessExceptionsLiveWithTheirThrowers",
        "Packages that hold nothing but exceptions, which belong beside the code that throws them"
    ),

    /**
     * An abstract class that no class of the build extends.
     */
    ABSTRACT_CLASS(
        "AirnessAbstractClassIsExtended",
        "Abstract classes no class of the build extends, which are then either concrete or unused"
    ),

    /**
     * A deprecated class, method or field that the build still uses.
     */
    DEPRECATED_USE(
        "AirnessDeprecatedIsUnused",
        "Deprecated classes, methods and fields the build itself still uses, so their replacement is unfinished"
    );

    private final String id;
    private final String headline;

    StructureRule(String id, String headline) {
        this.id = id;
        this.headline = headline;
    }

    /**
     * The identifier a {@link SuppressWarnings} names to set a finding of the rule aside.
     *
     * @return such as {@code AirnessReturnValueIsRead}
     */
    String id() {
        return this.id;
    }

    /**
     * What the rule reports, with the identifier that suppresses one finding.
     *
     * @return the headline of the rule's verdict
     */
    String headline() {
        return this.headline + " (suppress one with @SuppressWarnings(\"" + this.id + "\"))";
    }
}
