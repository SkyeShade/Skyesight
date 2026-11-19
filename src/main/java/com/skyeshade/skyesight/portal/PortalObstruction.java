package com.skyeshade.skyesight.portal;

import com.skyeshade.skyesight.api.SkyesightPortalRaycast.Link;
import com.skyeshade.skyesight.server.portal.PortalInteractionContext;
import com.skyeshade.skyesight.server.portal.TraversalPortalManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Entities standing in a traversable portal occupy space in the world on its far side.
 * <p>
 * Vanilla refuses to place a block where an entity is, by asking the level the block goes into which
 * entities overlap it. An entity straddling a portal is only listed in the level it entered from, so the
 * level on the far side knew nothing of the half reaching into it: a player could place a block into
 * their own legs through the opening and was then shoved out of it.
 * <p>
 * Only the part of the entity past the portal plane counts, clipped to the aperture. The plane may cut
 * through the middle of a block cell, so this is done on exact boxes rather than on cells: whatever is
 * short of the plane is still in the near world and cannot touch a far-side block.
 */
public final class PortalObstruction {
    /** Mapping a box through a portal is not exact in floating point; faces that merely touch must not count. */
    private static final double TOUCH_TOLERANCE = 1e-5;

    private PortalObstruction() {
    }

    /**
     * The part of {@code bounds} that reaches through {@code link}, as boxes in the destination.
     *
     * @param owner the point that decides which side of the plane the entity belongs to
     */
    public static List<AABB> projected(Link link, AABB bounds, Vec3 owner) {
        if (!PortalCollisionMath.supported(link.source()) || !PortalCollisionMath.supported(link.target()))
            return List.of();
        AABB local = PortalCollisionMath.map(bounds, p -> PortalTraversalMath.local(link.source(), p));
        if (local.minZ >= 0 || local.maxZ <= 0) return List.of();
        int sign = PortalTraversalMath.local(link.source(), owner).z >= 0 ? 1 : -1;
        if (!link.sidedness().allows(sign)) return List.of();
        VoxelShape far = link.aperture() instanceof PortalRegionAperture region ? region.half(bounds, sign)
                : Shapes.joinUnoptimized(Shapes.create(bounds), PortalCollisionMath.apertureHalf(link, sign, 32), BooleanOp.AND);
        var result = new ArrayList<AABB>();
        for (AABB part : far.toAabbs()) result.add(PortalCollisionMath.transform(part, link.source(), link.target()));
        return result;
    }

    /** Whether the part of {@code bounds} reaching through {@code link} overlaps {@code shape} in the destination. */
    public static boolean intersects(Link link, AABB bounds, Vec3 owner, VoxelShape shape) {
        for (AABB part : projected(link, bounds, owner)) {
            if (part.getXsize() <= 2 * TOUCH_TOLERANCE || part.getYsize() <= 2 * TOUCH_TOLERANCE
                    || part.getZsize() <= 2 * TOUCH_TOLERANCE) continue;
            if (Shapes.joinIsNotEmpty(shape, Shapes.create(part.deflate(TOUCH_TOLERANCE)), BooleanOp.AND)) return true;
        }
        return false;
    }

    /**
     * The far-side counterpart of {@code EntityGetter.isUnobstructed}: true when an entity in another
     * level reaches through a portal into {@code shape}, which is in {@code level}'s coordinates.
     */
    public static boolean blocked(Level level, @Nullable Entity ignored, VoxelShape shape) {
        if (shape.isEmpty()) return false;
        if (level instanceof ServerLevel server) {
            if (!TraversalPortalManager.hasLinks()) return false;
            for (ServerLevel source : server.getServer().getAllLevels())
                for (Link link : TraversalPortalManager.links(source.dimension()))
                    if (blocked(source, link, level, ignored, shape)) return true;
            return false;
        }
        var client = PortalCollisions.clientAccess();
        Level physical = client == null ? null : client.physical();
        // The client only owns real entities in its physical level; visual copies are the server's concern.
        if (physical == null || physical == level) return false;
        for (Link link : client.links(physical)) if (blocked(physical, link, level, ignored, shape)) return true;
        return false;
    }

    private static boolean blocked(Level source, Link link, Level level, @Nullable Entity ignored, VoxelShape shape) {
        if (!link.target().dimension().equals(level.dimension())) return false;
        if (!PortalCollisionMath.supported(link.source()) || !PortalCollisionMath.supported(link.target())) return false;
        AABB query = PortalCollisionMath.transform(shape.bounds(), link.target(), link.source()).inflate(TOUCH_TOLERANCE);
        // An interaction scope reports its actor at the destination. The entity's own box is needed here.
        try (var real = PortalInteractionContext.sourceScope()) {
            for (Entity entity : source.getEntities((Entity) null, query, EntitySelector.NO_SPECTATORS)) {
                if (entity.isRemoved() || !entity.blocksBuilding
                        || ignored != null && entity.isPassengerOfSameVehicle(ignored)) continue;
                Vec3 owner = link.aperture() instanceof PortalRegionAperture && entity instanceof Player
                        ? entity.getEyePosition() : entity.position();
                if (intersects(link, entity.getBoundingBox(), owner, shape)) return true;
            }
        }
        return false;
    }
}
