package org.sample;

/**
 * Dispatches events through an explicit switch whose branches perform actions.
 */
public final class EventDispatch {

    private final Runnable action;

    /**
     * Keeps the action dispatched by an event.
     *
     * @param action the action to run
     */
    public EventDispatch(Runnable action) {
        this.action = action;
    }

    /**
     * Dispatches a known event and rejects every unknown event explicitly.
     *
     * @param event the event kind
     * @throws IllegalArgumentException when the event kind is unknown
     */
    public void dispatch(int event) {
        switch (event) {
            case 1 -> this.action.run();
            case 2 -> throw new IllegalArgumentException("The event was refused");
            default -> throw new IllegalArgumentException("The event is unknown");
        }
    }
}
