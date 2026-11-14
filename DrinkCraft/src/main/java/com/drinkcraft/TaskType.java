package com.drinkcraft;

public enum TaskType {
    // Checked by polling player state every half-second
    OBTAIN(true),
    ENTER_NETHER(true),
    ENTER_END(true),
    REACH_Y_BELOW(true),
    REACH_Y_ABOVE(true),

    // Triggered by events
    CRAFT(false),
    KILL(false),
    EAT(false),
    BREAK(false),
    PLACE(false),
    FISH(false),
    TAME(false),
    BREED(false),
    SLEEP(false);

    private final boolean polled;

    TaskType(boolean polled) {
        this.polled = polled;
    }

    public boolean isPolled() {
        return polled;
    }

    /** Whether this task type needs a "target" in config. */
    public boolean needsTarget() {
        return switch (this) {
            case OBTAIN, CRAFT, KILL, EAT, BREAK, PLACE -> true;
            default -> false;
        };
    }
}
