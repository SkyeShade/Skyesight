package com.skyeshade.skyesight.api;

/**
 * What a camera view draws. {@code publishWatchRegion} asks the server to stream chunks and entities around a
 * same-dimension camera that may be far from the player; cross-dimension cameras always stream their own.
 */
public record SkyesightViewRenderOptions(
        boolean sky,
        boolean terrain,
        boolean blockEntities,
        boolean entities,
        boolean particles,
        boolean publishWatchRegion
) {
    /** Everything drawn, no watch region. */
    public static final SkyesightViewRenderOptions DEFAULT =
            new SkyesightViewRenderOptions(true, true, true, true, true, false);

    /** {@link #DEFAULT}. */
    public static SkyesightViewRenderOptions defaults() {
        return DEFAULT;
    }

    /** A copy with the sky switched on or off. */
    public SkyesightViewRenderOptions withSky(boolean sky) {
        return new SkyesightViewRenderOptions(
                sky,
                this.terrain,
                this.blockEntities,
                this.entities,
                this.particles,
                this.publishWatchRegion
        );
    }

    /** A copy with terrain switched on or off. */
    public SkyesightViewRenderOptions withTerrain(boolean terrain) {
        return new SkyesightViewRenderOptions(
                this.sky,
                terrain,
                this.blockEntities,
                this.entities,
                this.particles,
                this.publishWatchRegion
        );
    }

    /** A copy with block entities switched on or off. */
    public SkyesightViewRenderOptions withBlockEntities(boolean blockEntities) {
        return new SkyesightViewRenderOptions(
                this.sky,
                this.terrain,
                blockEntities,
                this.entities,
                this.particles,
                this.publishWatchRegion
        );
    }

    /** A copy with entities switched on or off. */
    public SkyesightViewRenderOptions withEntities(boolean entities) {
        return new SkyesightViewRenderOptions(
                this.sky,
                this.terrain,
                this.blockEntities,
                entities,
                this.particles,
                this.publishWatchRegion
        );
    }

    /** A copy with particles switched on or off. */
    public SkyesightViewRenderOptions withParticles(boolean particles) {
        return new SkyesightViewRenderOptions(
                this.sky,
                this.terrain,
                this.blockEntities,
                this.entities,
                particles,
                this.publishWatchRegion
        );
    }

    /** A copy that does or doesn't publish a watch region. */
    public SkyesightViewRenderOptions withWatchRegion(boolean publishWatchRegion) {
        return new SkyesightViewRenderOptions(
                this.sky,
                this.terrain,
                this.blockEntities,
                this.entities,
                this.particles,
                publishWatchRegion
        );
    }
}
