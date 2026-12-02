package com.skyeshade.skyesight.api;

import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * One side of a portal: a rectangle in a dimension.
 * <p>
 * {@code center} is the middle of the rectangle. {@code facing} is the direction you look when you look into it;
 * the side you stand on to do that is the front, and the normal points back at you. {@code rotation} is derived
 * from {@code facing} unless you pass your own (null means derive it). Width and height are in blocks, at most
 * {@link #MAX_SIZE}. {@code id} is a label for logs and debugging; pairs are identified by their UUID instead.
 */
public record PortalEndpoint(
        String id,
        ResourceKey<Level> dimension,
        Vec3 center,
        Direction facing,
        Quaternionf rotation,
        float width,
        float height
) {
    /** Width used by the factories that don't take a size. */
    public static final float DEFAULT_WIDTH = 1.0F;
    /** Height used by the factories that don't take a size. */
    public static final float DEFAULT_HEIGHT = 2.0F;
    /** Largest allowed width or height, in blocks. */
    public static final float MAX_SIZE = 64.0F;

    public PortalEndpoint {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Portal endpoint id cannot be null or blank");
        }
        if (dimension == null) {
            throw new IllegalArgumentException("Portal endpoint dimension cannot be null");
        }
        if (center == null) {
            throw new IllegalArgumentException("Portal endpoint center cannot be null");
        }
        if (facing == null) {
            throw new IllegalArgumentException("Portal endpoint facing cannot be null");
        }
        if (rotation == null) {
            rotation = rotationForFacing(facing);
        } else {
            rotation = new Quaternionf(rotation);
        }
        validateSize(width, height);
    }

    /** A {@link #DEFAULT_WIDTH} by {@link #DEFAULT_HEIGHT} endpoint. */
    public static PortalEndpoint of(String id, ResourceKey<Level> dimension, Vec3 center, Direction facing) {
        return of(id, dimension, center, facing, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    /** The usual way to make an endpoint. */
    public static PortalEndpoint of(String id, ResourceKey<Level> dimension, Vec3 center, Direction facing, float width, float height) {
        return new PortalEndpoint(id, dimension, center, facing, rotationForFacing(facing), width, height);
    }

    /** Overworld shorthand, default size. */
    public static PortalEndpoint of(String id, Vec3 center, Direction facing) {
        return of(id, Level.OVERWORLD, center, facing, DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    /** Overworld shorthand. */
    public static PortalEndpoint of(String id, Vec3 center, Direction facing, float width, float height) {
        return of(id, Level.OVERWORLD, center, facing, width, height);
    }

    /**
     * An endpoint lying flat on a surface, the way a portal gun puts one on a wall, floor or ceiling.
     * {@code normal} points out of the surface, towards whoever looks into it; {@code up} is the direction of
     * the endpoint's top edge and must lie in the surface. On a wall {@code up} is usually {@link Direction#UP};
     * on a floor or ceiling it is the way the portal's top points.
     */
    public static PortalEndpoint onSurface(String id, ResourceKey<Level> dimension, Vec3 center,
                                           Direction normal, Direction up, float width, float height) {
        if (normal == null || up == null || normal.getAxis() == up.getAxis()) {
            throw new IllegalArgumentException("Portal endpoint up must be perpendicular to its normal");
        }
        return new PortalEndpoint(id, dimension, center, normal.getOpposite(), rotationFor(normal, up), width, height);
    }

    /** The rotation of an endpoint whose front faces {@code normal} with its top edge towards {@code up}. */
    public static Quaternionf rotationFor(Direction normal, Direction up) {
        var n = normal.step();
        var u = up.step();
        var right = new org.joml.Vector3f(u).cross(n);
        // Columns are the endpoint's local x (right), y (up) and z (normal) in world space.
        return new org.joml.Matrix3f(right.x, right.y, right.z, u.x, u.y, u.z, n.x, n.y, n.z)
                .getNormalizedRotation(new Quaternionf());
    }

    /** A copy with a new size. */
    public PortalEndpoint size(float width, float height) {
        return new PortalEndpoint(this.id, this.dimension, this.center, this.facing, this.rotation, width, height);
    }

    /** A copy in another dimension. */
    public PortalEndpoint withDimension(ResourceKey<Level> dimension) {
        return new PortalEndpoint(this.id, dimension, this.center, this.facing, this.rotation, this.width, this.height);
    }

    /**
     * An endpoint flush against the face of {@code clickedPos}, the way the debug sticks place one. On a wall
     * face it faces into the block; on a floor or ceiling it falls back to {@code playerFacing}.
     */
    public static PortalEndpoint fromBlockHit(
            String id,
            ResourceKey<Level> dimension,
            BlockPos clickedPos,
            Direction clickedFace,
            Direction playerFacing,
            float width,
            float height
    ) {
        Direction facing = clickedFace.getAxis().isHorizontal() ? clickedFace.getOpposite() : playerFacing;
        if (facing == null || !facing.getAxis().isHorizontal()) {
            facing = Direction.NORTH;
        }

        Vec3 center;
        if (clickedFace.getAxis().isHorizontal()) {
            center = new Vec3(
                    clickedPos.getX() + 0.5D + clickedFace.getStepX() * 0.501D,
                    clickedPos.getY() + height * 0.5D,
                    clickedPos.getZ() + 0.5D + clickedFace.getStepZ() * 0.501D
            );
        } else {
            center = new Vec3(
                    clickedPos.getX() + 0.5D,
                    clickedPos.getY() + (clickedFace == Direction.UP ? 1.0D : 0.0D) + height * 0.5D,
                    clickedPos.getZ() + 0.5D
            );
        }
        return of(id, dimension, center, facing, width, height);
    }

    /** Throws unless both sizes are finite, positive and at most {@link #MAX_SIZE}. */
    public static void validateSize(float width, float height) {
        if (!Float.isFinite(width) || !Float.isFinite(height)) {
            throw new IllegalArgumentException("Portal endpoint width/height must be finite");
        }
        if (width <= 0.0F || height <= 0.0F) {
            throw new IllegalArgumentException("Portal endpoint width/height must be positive");
        }
        if (width > MAX_SIZE || height > MAX_SIZE) {
            throw new IllegalArgumentException("Portal endpoint width/height must be <= " + MAX_SIZE);
        }
    }

    /** The rotation an endpoint gets for {@code facing} when you don't pass one. */
    public static Quaternionf rotationForFacing(Direction facing) {
        return switch (facing) {
            case NORTH -> new Quaternionf();
            case EAST -> rotationFromYawPitchRoll(-90.0F, 0.0F, 0.0F);
            case SOUTH -> rotationFromYawPitchRoll(180.0F, 0.0F, 0.0F);
            case WEST -> rotationFromYawPitchRoll(90.0F, 0.0F, 0.0F);
            case UP -> rotationFromYawPitchRoll(0.0F, -90.0F, 0.0F);
            case DOWN -> rotationFromYawPitchRoll(0.0F, 90.0F, 0.0F);
        };
    }

    /** A rotation from degrees, applied yaw (Y), then pitch (X), then roll (Z). For tilted endpoints. */
    public static Quaternionf rotationFromYawPitchRoll(float yawDegrees, float pitchDegrees, float rollDegrees) {
        return new Quaternionf()
                .rotateY((float) Math.toRadians(yawDegrees))
                .rotateX((float) Math.toRadians(pitchDegrees))
                .rotateZ((float) Math.toRadians(rollDegrees));
    }
}
