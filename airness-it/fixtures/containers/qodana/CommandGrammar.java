package org.sample;

/**
 * Reads a request into the name the run works with.
 */
public final class CommandGrammar {

    /**
     * Reads one request.
     *
     * @param request the request to read
     * @return what the request parsed to
     */
    public ParseResult parse(CommandRequest request) {
        return new ParseResult(request.description());
    }
}
