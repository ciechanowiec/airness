package org.sample;

/**
 * Deliberately omits a default so the specific switch safety inspection has a negative control.
 */
public final class IncompleteDispatch {

    private final Runnable action;

    /**
     * Keeps the action dispatched by an event.
     *
     * @param action the action to run
     */
    public IncompleteDispatch(Runnable action) {
        this.action = action;
    }

    /**
     * Deliberately leaves unknown events unhandled.
     *
     * @param event the event kind
     * @throws IllegalArgumentException when the event kind is refused
     */
    public void dispatch(int event) {
        switch (event) {
            case 1 -> this.action.run();
            case 2 -> throw new IllegalArgumentException("The event was refused");
        }
    }
}
