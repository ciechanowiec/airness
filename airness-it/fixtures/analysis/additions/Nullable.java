package org.jspecify.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

/**
 * A copy of a class a dependency ships.
 */
@Target(ElementType.TYPE_USE)
public @interface Nullable {
}
