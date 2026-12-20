package org.sample;

/**
 * The outcome of reading one request.
 *
 * @param name the name the request parsed to
 */
public record ParseResult(String name) {
}
