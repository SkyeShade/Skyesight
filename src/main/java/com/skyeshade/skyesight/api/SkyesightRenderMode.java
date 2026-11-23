package com.skyeshade.skyesight.api;

/** What a camera view renders. */
public enum SkyesightRenderMode {
    /** A composited scene image with opaque output alpha, including translucent scene content. */
    WORLD,
    /** A test pattern instead of the world, for checking texture plumbing without paying for a scene. */
    DEBUG_IMAGE
}
