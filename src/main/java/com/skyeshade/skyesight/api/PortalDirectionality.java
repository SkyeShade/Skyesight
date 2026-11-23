package com.skyeshade.skyesight.api;

/**
 * Which directions of a pair are open. TWO_WAY shows each endpoint through the other; A_TO_B only lets you
 * look through A, and B is a plain exit that shows nothing.
 */
public enum PortalDirectionality {
    A_TO_B, TWO_WAY;

    /** Whether the direction that starts at endpoint A ({@code fromA}) or B is open. */
    public boolean allows(boolean fromA) { return fromA || this == TWO_WAY; }
}
