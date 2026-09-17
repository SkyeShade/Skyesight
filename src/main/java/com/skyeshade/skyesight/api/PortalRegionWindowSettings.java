package com.skyeshade.skyesight.api;

/** Block units. Warm margin includes bounded movement look-ahead and a cell-boundary dead band. */
public record PortalRegionWindowSettings(int visibleSize, int warmMargin, int lookAhead, int hysteresis) {
    /** Bounds local cell enumeration to at most 16,641 cells, irrespective of total region length. */
    public static final int MAX_WARM_DIAMETER = 2048;
    public static final PortalRegionWindowSettings DEFAULT = new PortalRegionWindowSettings(128,32,16,8);
    public PortalRegionWindowSettings {
        if(visibleSize<32 || warmMargin<16 || (long)visibleSize+2L*warmMargin>MAX_WARM_DIAMETER
                || lookAhead<0 || hysteresis<1 || (long)lookAhead+hysteresis+8>warmMargin)
            throw new IllegalArgumentException("Region warm diameter must be <= 2048 blocks; margin must contain look-ahead + hysteresis + 8");
    }
    public int minimumChunkRadius() { return (int)Math.ceil((visibleSize*.5+warmMargin)/16)+1; }
}
