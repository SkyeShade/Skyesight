package com.skyeshade.skyesight.api;

/** What a camera view renders. */
public enum SkyesightRenderMode {
    /** A composited scene image with opaque output alpha, including translucent scene content. */
    WORLD,
    /** The same scene without forcing the output alpha opaque, for looking at what the passes write. */
    DEBUG_IMAGE
}
