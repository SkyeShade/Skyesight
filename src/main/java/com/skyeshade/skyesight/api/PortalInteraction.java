package com.skyeshade.skyesight.api;

/**
 * What players can do through a window, set per pair or region. The server checks every action again from the
 * player's real eye, reach and permissions; this only says what kinds of action are allowed at all.
 */
public enum PortalInteraction {
    /** Nothing goes through. The window is only something to look at. The default. */
    NONE,
    /** Attack and right-click entities on the other side. Blocks can't be touched. */
    ENTITIES,
    /** Entities, plus mining, placing and using blocks and opening containers on the other side. */
    FULL;

    /** Whether entities can be attacked and used through the window. */
    public boolean entities() {
        return this != NONE;
    }

    /** Whether blocks can be mined, placed on and used through the window. */
    public boolean blocks() {
        return this == FULL;
    }
}
