package org.sample;

/**
 * A static-only class that declares a main and carries no annotation.
 */
public final class Tool {

    /**
     * Runs the tool.
     *
     * @param args the command line arguments
     */
    static void main(String[] args) {
        IO.println(args.length);
    }
}
