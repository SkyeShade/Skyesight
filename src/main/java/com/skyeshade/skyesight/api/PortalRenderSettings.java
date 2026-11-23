package com.skyeshade.skyesight.api;

/**
 * How much of the far side a portal view draws, per direction of a pair. Radii are in chunks.
 * <p>
 * {@code stencilRef} is assigned automatically when left at {@link #AUTO_STENCIL_REF}. {@code rendersView} false
 * keeps the endpoint registered without drawing anything through it. Start from {@link #defaults()} and change
 * what you need; smaller terrain and entity radii are the main knob for cost.
 */
public record PortalRenderSettings(
        boolean enabled,
        boolean rendersView,
        int stencilRef,
        int terrainChunkRadius,
        int portalOwnedRenderRadiusChunks,
        int sameDimPlayerLoadedReuseRadiusChunks,
        boolean reusePlayerLoadedChunksForSameDim,
        int entityChunkRadius,
        int blockEntityChunkRadius,
        int blockUpdateChunkRadius,
        boolean renderSky,
        boolean renderTerrain,
        boolean renderTranslucent,
        boolean renderEntities,
        boolean renderBlockEntities,
        boolean renderParticles,
        PortalStencilMask stencilMask
) {
    /** Let the registry pick a free stencil reference. Use this unless you have a reason not to. */
    public static final int AUTO_STENCIL_REF = 0;
    /** How far a same-dimension view reuses chunks the player already has loaded. */
    public static final int DEFAULT_SAME_DIM_PLAYER_LOADED_REUSE_RADIUS_CHUNKS = 10;

    /**
     * Short form: the portal-owned radius follows {@code terrainChunkRadius}, same-dimension views reuse the
     * player's chunks, and there is no mask.
     */
    public PortalRenderSettings(
            boolean enabled,
            boolean rendersView,
            int stencilRef,
            int terrainChunkRadius,
            int entityChunkRadius,
            int blockEntityChunkRadius,
            int blockUpdateChunkRadius,
            boolean renderSky,
            boolean renderTerrain,
            boolean renderTranslucent,
            boolean renderEntities,
            boolean renderBlockEntities,
            boolean renderParticles
    ) {
        this(
                enabled,
                rendersView,
                stencilRef,
                terrainChunkRadius,
                terrainChunkRadius,
                DEFAULT_SAME_DIM_PLAYER_LOADED_REUSE_RADIUS_CHUNKS,
                true,
                entityChunkRadius,
                blockEntityChunkRadius,
                blockUpdateChunkRadius,
                renderSky,
                renderTerrain,
                renderTranslucent,
                renderEntities,
                renderBlockEntities,
                renderParticles,
                null
        );
    }


    /** Everything on, 8 chunks of terrain, 4 of entities, and an automatically assigned stencil reference. */
    public static PortalRenderSettings defaults() {
        return new PortalRenderSettings(
                true,
                true,
                AUTO_STENCIL_REF,
                8,
                8,
                DEFAULT_SAME_DIM_PLAYER_LOADED_REUSE_RADIUS_CHUNKS,
                true,
                4,
                8,
                8,
                true,
                true,
                true,
                true,
                true,
                true,
                null
        );
    }

    /** A copy with a fixed stencil reference. Leave it at {@link #AUTO_STENCIL_REF} unless you manage refs yourself. */
    public PortalRenderSettings withStencilRef(int stencilRef) {
        return new PortalRenderSettings(
                this.enabled,
                this.rendersView,
                stencilRef,
                this.terrainChunkRadius,
                this.portalOwnedRenderRadiusChunks,
                this.sameDimPlayerLoadedReuseRadiusChunks,
                this.reusePlayerLoadedChunksForSameDim,
                this.entityChunkRadius,
                this.blockEntityChunkRadius,
                this.blockUpdateChunkRadius,
                this.renderSky,
                this.renderTerrain,
                this.renderTranslucent,
                this.renderEntities,
                this.renderBlockEntities,
                this.renderParticles,
                this.stencilMask
        );
    }

    /** A copy with a mask. Not allowed on pairs; use {@link PortalAperture} there. */
    public PortalRenderSettings withStencilMask(PortalStencilMask stencilMask) {
        return new PortalRenderSettings(
                this.enabled,
                this.rendersView,
                this.stencilRef,
                this.terrainChunkRadius,
                this.portalOwnedRenderRadiusChunks,
                this.sameDimPlayerLoadedReuseRadiusChunks,
                this.reusePlayerLoadedChunksForSameDim,
                this.entityChunkRadius,
                this.blockEntityChunkRadius,
                this.blockUpdateChunkRadius,
                this.renderSky,
                this.renderTerrain,
                this.renderTranslucent,
                this.renderEntities,
                this.renderBlockEntities,
                this.renderParticles,
                stencilMask
        );
    }
}
