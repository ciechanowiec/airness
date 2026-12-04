package eu.ciechanowiec.airness.governance.template;

import java.util.Collection;

/**
 * One call on a fragment, as the expression that made it named its parts.
 *
 * <p>Either name may be left out, and each absence means something the caller has to answer for. A
 * call that names no template reaches the document it was written in, and a call that names no
 * fragment reaches a whole template rather than a declaration inside one.
 *
 * @param template        the template the call reaches, and nothing when it reaches its own document
 * @param fragment        the fragment the call reaches, and nothing when it reaches a whole template
 * @param supplied        the positional arguments or named assignments the call hands over
 * @param argumentsListed whether the call writes an argument list, including an empty one
 */
public record FragmentCall(String template, String fragment, FragmentArguments supplied, boolean argumentsListed) {

    /**
     * How many arguments the call hands over.
     *
     * @return the number of positional arguments or named assignments
     */
    public int arguments() {
        return this.supplied.count();
    }

    /**
     * Whether the arguments the call hands over cannot fill the parameters a fragment declares.
     *
     * @param declared the parameters the fragment declares
     * @return whether the call is refused by that declaration
     */
    public boolean rejects(Collection<String> declared) {
        return this.supplied.rejects(declared);
    }

    /**
     * Whether the call reaches the document it was written in rather than another one.
     *
     * @return whether the call names no template
     */
    boolean local() {
        return this.template.isEmpty();
    }

    /**
     * Whether the call reaches a whole template rather than a fragment declared in one.
     *
     * @return whether the call names no fragment
     */
    public boolean whole() {
        return this.fragment.isEmpty();
    }
}
