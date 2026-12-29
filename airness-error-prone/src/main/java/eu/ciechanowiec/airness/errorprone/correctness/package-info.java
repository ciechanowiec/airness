/**
 * Compiler checks of code that compiles yet computes something other than it reads as: an ordering that
 * overflows or ignores an argument, an equality that changes with the object, a copy that drops a field, a
 * format string built from data, a comparison that can never match, a cast that wraps a value silently, a
 * signature that names a type its callers cannot see and a field reached past the methods of its object.
 */
@NullMarked
package eu.ciechanowiec.airness.errorprone.correctness;

import org.jspecify.annotations.NullMarked;
