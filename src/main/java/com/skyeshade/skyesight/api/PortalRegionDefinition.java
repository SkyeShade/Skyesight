package com.skyeshade.skyesight.api;

import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import java.util.Objects;

/**
 * A portal region: a large flat opening, made of strips, that maps one frame onto another.
 * <p>
 * {@code source} and {@code destination} place the surface in each dimension; their U and V axes span the plane
 * and the normal is the third axis. {@code shape} says which parts of the plane are open. {@code bidirectional}
 * also opens the reverse view from the destination. Clients only draw a window of the region around the viewer
 * ({@code windowSettings}), so a region can be very long without costing more.
 * <p>
 * Radii are in chunks: {@code renderRadiusChunks} of terrain (at most {@link #MAX_RENDER_RADIUS}), entities
 * within {@code entityRadiusChunks}, and {@code simulationRadiusChunks} of the far side kept ticking on the server
 * while someone looks through (0 for none). Each radius must fit inside the one before it.
 * {@code activationDistance} is how close, in blocks, a viewer has to be to the plane before the region streams.
 * {@code entitySplicing} and {@code interaction} work as on pairs.
 */
public record PortalRegionDefinition(ResourceLocation id, PortalRegionFrame source, PortalRegionFrame destination,
        PortalRegionShape shape, PortalSidedness sidedness, boolean bidirectional,
        double activationDistance, int renderRadiusChunks, int entityRadiusChunks, int simulationRadiusChunks,
        PortalRegionWindowSettings windowSettings, boolean entitySplicing, PortalInteraction interaction) {
    /** Largest terrain radius, in chunks. */
    public static final int MAX_RENDER_RADIUS = 128;
    /** Without interaction. */
    public PortalRegionDefinition(ResourceLocation id, PortalRegionFrame source, PortalRegionFrame destination,
            PortalRegionShape shape, PortalSidedness sidedness, boolean bidirectional,
            double activationDistance, int renderRadiusChunks, int entityRadiusChunks, int simulationRadiusChunks,
            PortalRegionWindowSettings windowSettings, boolean entitySplicing) {
        this(id,source,destination,shape,sidedness,bidirectional,activationDistance,renderRadiusChunks,entityRadiusChunks,
                simulationRadiusChunks,windowSettings,entitySplicing,PortalInteraction.NONE);
    }
    /** Without entity splicing. */
    public PortalRegionDefinition(ResourceLocation id, PortalRegionFrame source, PortalRegionFrame destination,
            PortalRegionShape shape, PortalSidedness sidedness, boolean bidirectional,
            double activationDistance, int renderRadiusChunks, int entityRadiusChunks, int simulationRadiusChunks,
            PortalRegionWindowSettings windowSettings) {
        this(id,source,destination,shape,sidedness,bidirectional,activationDistance,renderRadiusChunks,entityRadiusChunks,
                simulationRadiusChunks,windowSettings,false);
    }
    /** Default window settings, no splicing. */
    public PortalRegionDefinition(ResourceLocation id, PortalRegionFrame source, PortalRegionFrame destination,
            PortalRegionShape shape, PortalSidedness sidedness, boolean bidirectional,
            double activationDistance, int renderRadiusChunks, int entityRadiusChunks, int simulationRadiusChunks) {
        this(id,source,destination,shape,sidedness,bidirectional,activationDistance,renderRadiusChunks,entityRadiusChunks,
                simulationRadiusChunks,PortalRegionWindowSettings.DEFAULT);
    }
    /** No simulation radius, default window settings, no splicing. */
    public PortalRegionDefinition(ResourceLocation id, PortalRegionFrame source, PortalRegionFrame destination,
            PortalRegionShape shape, PortalSidedness sidedness, boolean bidirectional,
            double activationDistance, int renderRadiusChunks, int entityRadiusChunks) {
        this(id,source,destination,shape,sidedness,bidirectional,activationDistance,renderRadiusChunks,entityRadiusChunks,0);
    }
    public PortalRegionDefinition {
        Objects.requireNonNull(id); Objects.requireNonNull(source); Objects.requireNonNull(destination);
        Objects.requireNonNull(shape); Objects.requireNonNull(sidedness);
        Objects.requireNonNull(windowSettings); Objects.requireNonNull(interaction);
        if (!Double.isFinite(activationDistance) || activationDistance <= 0
                || renderRadiusChunks < 1 || renderRadiusChunks > MAX_RENDER_RADIUS || entityRadiusChunks < 0
                || entityRadiusChunks > renderRadiusChunks || simulationRadiusChunks < 0
                || simulationRadiusChunks > entityRadiusChunks) throw new IllegalArgumentException("Invalid local region radii");
        if(renderRadiusChunks<windowSettings.minimumChunkRadius()) throw new IllegalArgumentException("Terrain radius must contain the warm window");
        if(renderRadiusChunks<projectedRadius(destination,windowSettings) || bidirectional && renderRadiusChunks<projectedRadius(source,windowSettings))
            throw new IllegalArgumentException("Terrain radius must contain the oriented destination warm window");
    }
    /** The rotation that carries source directions to destination directions. */
    public Quaternionf mappingRotation() { return PortalTraversalMath.rotation(source.rotation(),destination.rotation()); }
    /** Where a source-side point appears on the destination side. */
    public Vec3 mapPosition(Vec3 p) { return destination.origin().add(mapVelocity(p.subtract(source.origin()))); }
    /** A source-side direction or velocity, rotated to the destination. */
    public Vec3 mapVelocity(Vec3 v) { return PortalTraversalMath.rotate(v,mappingRotation()); }
    /** The inverse of {@link #mapPosition}. */
    public Vec3 inversePosition(Vec3 p) {
        return source.origin().add(PortalTraversalMath.rotate(p.subtract(destination.origin()),mappingRotation().conjugate()));
    }
    /** The same region seen from the destination, with source and destination swapped. */
    public PortalRegionDefinition reversed() {
        var reversedShape = new PortalRegionShape(shape.strips().stream()
                .map(s -> new PortalRegionShape.Strip(-s.maxU(),s.minV(),-s.minU(),s.maxV())).toList());
        return new PortalRegionDefinition(id,destination,source,reversedShape,sidedness,bidirectional,
                activationDistance,renderRadiusChunks,entityRadiusChunks,simulationRadiusChunks,windowSettings,entitySplicing,interaction);
    }
    /** A copy with different window settings. */
    public PortalRegionDefinition withWindowSettings(PortalRegionWindowSettings value) {
        return new PortalRegionDefinition(id,source,destination,shape,sidedness,bidirectional,activationDistance,
                renderRadiusChunks,entityRadiusChunks,simulationRadiusChunks,value,entitySplicing,interaction);
    }
    /** A copy with entity splicing switched on or off. */
    public PortalRegionDefinition withEntitySplicing(boolean value) {
        return new PortalRegionDefinition(id,source,destination,shape,sidedness,bidirectional,activationDistance,
                renderRadiusChunks,entityRadiusChunks,simulationRadiusChunks,windowSettings,value,interaction);
    }
    /** Whether the point projects onto an open part of the source plane. */
    public boolean containsWorld(Vec3 point) { var p=source.local(point);return shape.contains(p.x,p.y); }
    private static int projectedRadius(PortalRegionFrame frame,PortalRegionWindowSettings settings) {
        var u=frame.tangentU();var v=frame.tangentV();double half=settings.visibleSize()*.5+settings.warmMargin();
        return (int)Math.ceil(half*Math.max(Math.abs(u.x)+Math.abs(v.x),Math.abs(u.z)+Math.abs(v.z))/16)+1;
    }
    /** A copy with a different interaction level. */
    public PortalRegionDefinition withInteraction(PortalInteraction value) {
        return new PortalRegionDefinition(id,source,destination,shape,sidedness,bidirectional,activationDistance,
                renderRadiusChunks,entityRadiusChunks,simulationRadiusChunks,windowSettings,entitySplicing,value);
    }
}
