package eu.ciechanowiec.airness.governance.software;

import java.util.regex.Pattern;
import lombok.experimental.UtilityClass;

/**
 * Recognizes licenses that can require source code to be available, whether the list allows them or not.
 */
@UtilityClass
final class Copyleft {

    private static final Pattern FAMILIES = Pattern.compile("GPL|MPL|EPL|CPL|CDDL|EUPL|OSL|Ruby");

    static boolean named(String expression) {
        return FAMILIES.matcher(expression).find();
    }
}
