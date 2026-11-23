package com.skyeshade.skyesight.api;

/** Which side of a {@link SkyesightClipPlane} to keep when clipping. */
public enum ClipSide {
    /** POSITIVE keeps the side the normal points to, NEGATIVE the other side, NONE keeps everything. */
    POSITIVE, NEGATIVE, NONE;

    /** POSITIVE and NEGATIVE swap; NONE stays NONE. */
    public ClipSide opposite() {
        return this == POSITIVE ? NEGATIVE : this == NEGATIVE ? POSITIVE : NONE;
    }
}
