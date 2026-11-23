package com.skyeshade.skyesight.api;

/**
 * How big a window of a region each client draws, in blocks. {@code visibleSize} is the drawn square;
 * {@code warmMargin} is extra terrain kept streamed around it, {@code lookAhead} shifts that warm area the way the
 * viewer is moving, and {@code hysteresis} stops the window from re-centering on every small step.
 */
public record PortalRegionWindowSettings(int visibleSize, int warmMargin, int lookAhead, int hysteresis) {
    /** Largest visible size plus twice the warm margin. */
    public static final int MAX_WARM_DIAMETER = 2048;
    /** 128 visible, 32 margin, 16 look-ahead, 8 hysteresis. */
    public static final PortalRegionWindowSettings DEFAULT = new PortalRegionWindowSettings(128,32,16,8);
    public PortalRegionWindowSettings {
        if(visibleSize<32 || warmMargin<16 || (long)visibleSize+2L*warmMargin>MAX_WARM_DIAMETER
                || lookAhead<0 || hysteresis<1 || (long)lookAhead+hysteresis+8>warmMargin)
            throw new IllegalArgumentException("Region warm diameter must be <= 2048 blocks; margin must contain look-ahead + hysteresis + 8");
    }
    /** The smallest terrain radius that holds the window and its margin. */
    public int minimumChunkRadius() { return (int)Math.ceil((visibleSize*.5+warmMargin)/16)+1; }
}
