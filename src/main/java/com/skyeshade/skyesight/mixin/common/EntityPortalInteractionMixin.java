package com.skyeshade.skyesight.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.skyeshade.skyesight.server.portal.PortalInteractionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * While a player acts through a portal, vanilla code asking where they are gets the pose carried through it.
 * These getters are hot, so they modify the return value (no callback allocation) and bail on one volatile read
 * when no interaction scope is open anywhere.
 */
@Mixin(Entity.class)
public abstract class EntityPortalInteractionMixin {
    private PortalInteractionContext skyesight$context() {
        return PortalInteractionContext.forEntity((Entity) (Object) this);
    }

    @ModifyReturnValue(method = "getBlockX", at = @At("RETURN"))
    private int skyesight$blockX(int original) {
        var c = skyesight$context();
        return c == null ? original : Mth.floor(c.position.x);
    }

    @ModifyReturnValue(method = "getBlockY", at = @At("RETURN"))
    private int skyesight$blockY(int original) {
        var c = skyesight$context();
        return c == null ? original : Mth.floor(c.position.y);
    }

    @ModifyReturnValue(method = "getBlockZ", at = @At("RETURN"))
    private int skyesight$blockZ(int original) {
        var c = skyesight$context();
        return c == null ? original : Mth.floor(c.position.z);
    }

    @ModifyReturnValue(method = "getX(D)D", at = @At("RETURN"))
    private double skyesight$scaledX(double original, double scale) {
        var c = skyesight$context();
        return c == null ? original : c.position.x + ((Entity) (Object) this).getBbWidth() * scale;
    }

    @ModifyReturnValue(method = "getY(D)D", at = @At("RETURN"))
    private double skyesight$scaledY(double original, double scale) {
        var c = skyesight$context();
        return c == null ? original : c.position.y + ((Entity) (Object) this).getBbHeight() * scale;
    }

    @ModifyReturnValue(method = "getZ(D)D", at = @At("RETURN"))
    private double skyesight$scaledZ(double original, double scale) {
        var c = skyesight$context();
        return c == null ? original : c.position.z + ((Entity) (Object) this).getBbWidth() * scale;
    }

    @ModifyReturnValue(method = "getEyeY", at = @At("RETURN"))
    private double skyesight$eyeY(double original) {
        var c = skyesight$context();
        // Vanilla reads the private position field here, not getY(). Reach and vertical placement
        // otherwise combine destination X/Z with source Y when the endpoints have different heights.
        return c == null ? original : c.position.y + ((Entity) (Object) this).getEyeHeight();
    }

    @ModifyReturnValue(method = "getBoundingBox", at = @At("RETURN"))
    private AABB skyesight$bounds(AABB original) {
        var c = skyesight$context();
        return c == null ? original : c.bounds;
    }

    @ModifyReturnValue(method = "level", at = @At("RETURN"))
    private Level skyesight$level(Level original) {
        var c = skyesight$context();
        return c == null ? original : c.level;
    }

    @ModifyReturnValue(method = "position", at = @At("RETURN"))
    private Vec3 skyesight$position(Vec3 original) {
        var c = skyesight$context();
        return c == null ? original : c.position;
    }

    @ModifyReturnValue(method = "blockPosition", at = @At("RETURN"))
    private BlockPos skyesight$block(BlockPos original) {
        var c = skyesight$context();
        return c == null ? original : BlockPos.containing(c.position);
    }

    @ModifyReturnValue(method = "getX()D", at = @At("RETURN"))
    private double skyesight$x(double original) {
        var c = skyesight$context();
        return c == null ? original : c.position.x;
    }

    @ModifyReturnValue(method = "getY()D", at = @At("RETURN"))
    private double skyesight$y(double original) {
        var c = skyesight$context();
        return c == null ? original : c.position.y;
    }

    @ModifyReturnValue(method = "getZ()D", at = @At("RETURN"))
    private double skyesight$z(double original) {
        var c = skyesight$context();
        return c == null ? original : c.position.z;
    }

    @ModifyReturnValue(method = "getYRot", at = @At("RETURN"))
    private float skyesight$yaw(float original) {
        var c = skyesight$context();
        return c == null ? original : c.yaw;
    }

    @ModifyReturnValue(method = "getXRot", at = @At("RETURN"))
    private float skyesight$pitch(float original) {
        var c = skyesight$context();
        return c == null ? original : c.pitch;
    }
}
