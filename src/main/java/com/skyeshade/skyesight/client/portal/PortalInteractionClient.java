package com.skyeshade.skyesight.client.portal;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.skyeshade.skyesight.api.internal.PortalBlockRaycast;
import com.skyeshade.skyesight.api.internal.PortalSeamPlacement;
import com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast;
import com.skyeshade.skyesight.client.render.SecondarySceneFrame;
import com.skyeshade.skyesight.client.world.SecondaryParticleCapture;
import com.skyeshade.skyesight.client.world.SecondaryParticleViews;
import com.skyeshade.skyesight.client.world.SkyesightVisualWorldManager;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.world.level.block.RenderShape;
import com.skyeshade.skyesight.mixin.client.PortalCarriedItemInvoker;
import com.skyeshade.skyesight.mixin.client.PortalOutlineInvoker;
import com.skyeshade.skyesight.network.*;
import com.skyeshade.skyesight.server.portal.PortalInteractionContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.*;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;

import java.util.ArrayList;

/**
 * One-hop predicted pick through portals whose interaction isn't NONE. The physical hit result never contains
 * destination coordinates. The client only sends intent; the server redoes the ray and every check.
 */
@EventBusSubscriber(modid = "skyesight", value = Dist.CLIENT)
public final class PortalInteractionClient {
    private static long sequence;
    private static SkyesightPortalRaycast.Link miningLink;
    private static ClientLevel miningLevel;

    public static ClientLevel interactionLevel() {
        var mc = Minecraft.getInstance();
        var context = PortalInteractionContext.forEntity(mc.player);
        return context != null && context.level instanceof ClientLevel client ? client : null;
    }

    public static boolean routeAction(Packet<?> packet) {
        if (interactionLevel() == null || mining == null || !(packet instanceof ServerboundPlayerActionPacket action))
            return false;
        var intent = switch (action.getAction()) {
            case START_DESTROY_BLOCK -> SkyesightPortalInteractionPayload.Action.START;
            case STOP_DESTROY_BLOCK -> SkyesightPortalInteractionPayload.Action.STOP;
            case ABORT_DESTROY_BLOCK -> SkyesightPortalInteractionPayload.Action.ABORT;
            default -> null;
        };
        if (intent == null) return false;
        ((PortalCarriedItemInvoker) Minecraft.getInstance().gameMode).skyesight$syncCarriedItem();
        PacketDistributor.sendToServer(new SkyesightPortalInteractionPayload(mining.portal(), mining.revision(), ++sequence, intent, action.getPos()));
        return true;
    }


    private static SkyesightPortalRaycast.Result selected;
    private static ClientLevel selectedLevel;
    private static SkyesightPortalRaycast.Step mining;
    private static ByteBufferBuilder overlayBuffer;

    public static ClientLevel destination(SkyesightPortalRaycast.Link link) {
        var world = SkyesightVisualWorldManager.get(link.id());
        if (world != null && world.environmentReady()) return world.level();
        var physical = Minecraft.getInstance().level;
        if (physical != null && physical.dimension().equals(link.target().dimension())
                && loaded(physical, link.target().center().add(-4, -4, -4), link.target().center().add(4, 4, 4)))
            return physical;
        var level = Minecraft.getInstance().level;
        return level != null && level.dimension().equals(link.target().dimension()) ? level : null;
    }

    public static boolean loaded(ClientLevel level, Vec3 from, Vec3 to) {
        if (level == null) return false;
        int minX = Mth.floor(Math.min(from.x, to.x)) >> 4, maxX = Mth.floor(Math.max(from.x, to.x)) >> 4;
        int minZ = Mth.floor(Math.min(from.z, to.z)) >> 4, maxZ = Mth.floor(Math.max(from.z, to.z)) >> 4;
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++) {
                var chunk = level.getChunkSource().getChunk(x, z, false);
                if (chunk == null || chunk instanceof EmptyLevelChunk) return false;
            }
        return true;
    }

    public static SkyesightPortalRaycast.Result pick() {
        return pick(1);
    }

    private static SkyesightPortalRaycast.Result pick(float partialTick) {
        var mc = Minecraft.getInstance();
        selected = null;
        selectedLevel = null;
        if (mc.player == null || mc.level == null || mc.gameMode == null) return null;
        var links = PortalInteractionLinksClient.links(mc.level.dimension());
        if (links.isEmpty()) return null;
        var access = new SkyesightPortalRaycast.WorldAccess() {
            ClientLevel current;
            int segment;

            public boolean available(ResourceKey<Level> dimension, Vec3 from, Vec3 to) {
                current = null;
                // After the portal boundary, use its watched scene first. Previously loaded main
                // chunks can still exist after a long teleport but no longer receive block updates.
                if (segment++ == 0 && dimension.equals(mc.level.dimension()) && loaded(mc.level, from, to))
                    current = mc.level;
                if (current == null) for (var link : links)
                    if (link.target().dimension().equals(dimension)) {
                        var level = destination(link);
                        if (loaded(level, from, to)) {
                            current = level;
                            break;
                        }
                    }
                if (current == null && dimension.equals(mc.level.dimension()) && loaded(mc.level, from, to))
                    current = mc.level;
                return current != null;
            }

            public Iterable<SkyesightPortalRaycast.Link> portals(ResourceKey<Level> dimension) {
                return PortalInteractionLinksClient.links(dimension);
            }

            public HitResult nearestHit(ResourceKey<Level> dimension, Vec3 from, Vec3 to) {
                return nearestHit(dimension,from,to,null,0);
            }
            public HitResult nearestHit(ResourceKey<Level> dimension, Vec3 from, Vec3 to,SkyesightPortalRaycast.Link entry,int side) {
                HitResult nearest = PortalBlockRaycast.clip(current,from,to,mc.player,entry,side);
                double distance = from.distanceToSqr(nearest.getLocation());
                var candidates = new ArrayList<>(current.getEntities(mc.player, new AABB(from, to).inflate(1), e -> e.isPickable() && !e.isSpectator()));
                for (var link : links) {
                    var world = SkyesightVisualWorldManager.get(link.id());
                    if (world != null && world.level() == current) for (var visual : world.entityStore().entities())
                        if (visual.entity().isPickable() && !visual.entity().isRemoved() && !visual.entity().getUUID().equals(mc.player.getUUID()))
                            candidates.add(visual.entity());
                }
                for (var e : candidates) {
                    var hit = e.getBoundingBox().inflate(e.getPickRadius()).clip(from, to);
                    if (hit.isPresent() && from.distanceToSqr(hit.get()) < distance) {
                        nearest = new EntityHitResult(e, hit.get());
                        distance = from.distanceToSqr(hit.get());
                    }
                }
                return nearest;
            }
        };
        var ray = SkyesightPortalRaycast.trace(access, mc.level.dimension(), mc.player.getEyePosition(partialTick), mc.player.getViewVector(partialTick),
                Math.max(mc.player.blockInteractionRange(), mc.player.entityInteractionRange()), 1);
        if (ray.chain().isEmpty()) return null;
        if (ray.end() == SkyesightPortalRaycast.End.HIT) {
            // A hit this portal doesn't allow (a block through an ENTITIES window) isn't a portal pick at all:
            // the window behaves as it would with interaction off.
            var step = ray.chain().getFirst();
            var link = links.stream().filter(l -> l.id().equals(step.portal()) && l.revision() == step.revision())
                    .findFirst().orElse(null);
            if (link == null || !allows(link, ray.hit())) return null;
        }
        selected = ray;
        selectedLevel = access.current;
        return ray;
    }

    private static boolean allows(SkyesightPortalRaycast.Link link, HitResult hit) {
        if (hit instanceof EntityHitResult) return link.interaction().entities();
        if (hit instanceof BlockHitResult) return link.interaction().blocks();
        return false;
    }

    public static void updatePick(float partialTick) {
        var mc = Minecraft.getInstance();
        var ray = pick(partialTick);
        if (ray != null) {
            mc.hitResult = BlockHitResult.miss(mc.player.getEyePosition(), Direction.UP, mc.player.blockPosition());
            mc.crosshairPickEntity = ray.hit() instanceof EntityHitResult hit ? hit.getEntity() : null;
        }
    }

    public static boolean attack(boolean initial, boolean held) {
        var mc = Minecraft.getInstance();
        var ray = pick();
        if (!held || ray == null || mc.player == null || mc.player.isUsingItem() || mc.player.isSpectator()) {
            stopMining();
            return ray != null;
        }
        if (initial && mc.player.isHandsBusy()) return true;
        if (ray.end() != SkyesightPortalRaycast.End.HIT) {
            stopMining();
            mc.hitResult = BlockHitResult.miss(mc.player.getEyePosition(), Direction.UP, mc.player.blockPosition());
            mc.crosshairPickEntity = null;
            return false; // Preserve Minecraft's native miss delay and swing behavior.
        }
        if (ray.end() == SkyesightPortalRaycast.End.HIT) {
            var event = ClientHooks.onClickInput(0, mc.options.keyAttack, InteractionHand.MAIN_HAND);
            if (event.isCanceled()) {
                stopMining();
                if (event.shouldSwingHand()) mc.player.swing(InteractionHand.MAIN_HAND);
                return true;
            }
            if (initial && ray.hit() instanceof EntityHitResult)
                send(ray, SkyesightPortalInteractionPayload.Action.ATTACK);
            else if (ray.hit() instanceof BlockHitResult) {
                mine(ray, initial);
            }
            if (event.shouldSwingHand()) mc.player.swing(InteractionHand.MAIN_HAND);
        }
        return true;
    }

    public static boolean use() {
        var mc = Minecraft.getInstance();
        var ray = pick();
        if (ray == null) return false;
        stopMining();
        // Empty space beyond an aperture is still an ordinary use-in-air action (bow, snowball,
        // food). Clear the hidden source hit, then let vanilla create the item/projectile locally.
        if (ray.end() != SkyesightPortalRaycast.End.HIT) {
            mc.hitResult = BlockHitResult.miss(mc.player.getEyePosition(), Direction.UP, mc.player.blockPosition());
            mc.crosshairPickEntity = null;
            return false;
        }
        if (ray.end() == SkyesightPortalRaycast.End.HIT && !mc.player.isHandsBusy()) {
            var event = ClientHooks.onClickInput(1, mc.options.keyUse, InteractionHand.MAIN_HAND);
            if (!event.isCanceled()) send(ray, SkyesightPortalInteractionPayload.Action.USE);
            if (event.shouldSwingHand() && !placementObstructed(ray)) mc.player.swing(InteractionHand.MAIN_HAND);
        }
        return true;
    }

    /**
     * Whether the block this use would place is refused because an entity is in the way, asked the same
     * way the server will ask it. The use is still sent, since the clicked block may have an interaction
     * of its own, but vanilla does not swing for a refused placement and neither should this.
     */
    private static boolean placementObstructed(SkyesightPortalRaycast.Result ray) {
        var mc = Minecraft.getInstance();
        if (!(ray.hit() instanceof BlockHitResult hit) || selectedLevel == null || ray.chain().isEmpty()) return false;
        var step = ray.chain().getFirst();
        var link = PortalInteractionLinksClient.links(mc.level.dimension()).stream()
                .filter(l -> l.id().equals(step.portal()) && l.revision() == step.revision()).findFirst().orElse(null);
        if (link == null) return false;
        for (var hand : InteractionHand.values()) {
            var stack = mc.player.getItemInHand(hand);
            if (stack.isEmpty()) continue;
            if (!(stack.getItem() instanceof net.minecraft.world.item.BlockItem item)) return false;
            var context = new net.minecraft.world.item.context.BlockPlaceContext(selectedLevel, mc.player, hand, stack, hit) {};
            if (!context.canPlace()) return false;
            var state = item.getBlock().getStateForPlacement(context);
            if (state == null) return false;
            // A cell on this side of a seam is owned by the physical level, as on the server.
            var own = PortalSeamPlacement.sourceCell(link, context.getClickedPos(), mc.player.getEyePosition());
            Level level = own == null ? selectedLevel : mc.level;
            var pos = own == null ? context.getClickedPos() : own;
            return !level.isUnobstructed(state, pos, CollisionContext.of(mc.player));
        }
        return false;
    }

    private static void send(SkyesightPortalRaycast.Result ray, SkyesightPortalInteractionPayload.Action action) {
        ((PortalCarriedItemInvoker) Minecraft.getInstance().gameMode).skyesight$syncCarriedItem();
        var step = ray.chain().getFirst();
        PacketDistributor.sendToServer(new SkyesightPortalInteractionPayload(step.portal(), step.revision(), ++sequence, action));
    }

    private static void mine(SkyesightPortalRaycast.Result ray, boolean initial) {
        var mc = Minecraft.getInstance();
        var step = ray.chain().getFirst();
        var link = PortalInteractionLinksClient.links(mc.level.dimension()).stream()
                .filter(l -> l.id().equals(step.portal()) && l.revision() == step.revision()).findFirst().orElse(null);
        if (link == null) {
            stopMining();
            return;
        }
        if (mining == null || !mining.portal().equals(step.portal()) || mining.revision() != step.revision() || miningLevel != selectedLevel) {
            stopMining();
            mc.gameMode.stopDestroyBlock();
            mining = step;
            miningLink = link;
            miningLevel = selectedLevel;
        }
        if (miningLevel == null) {
            stopMining();
            return;
        }
        var hit = (BlockHitResult) ray.hit();
        try (var ignored = PortalInteractionContext.open(mc.player, miningLevel, miningLink)) {
            if (initial) mc.gameMode.startDestroyBlock(hit.getBlockPos(), hit.getDirection());
            else if (mc.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection())) hitEffects(hit);
        }
    }

    /** The crumbs vanilla's continueAttack throws off a block being mined, which this path cancelled. */
    private static void hitEffects(BlockHitResult hit) {
        var mc = Minecraft.getInstance();
        if (miningLevel == mc.level) {
            mc.particleEngine.addBlockHitEffects(hit.getBlockPos(), hit);
            SecondaryParticleViews.replicate(mc.level, hit.getLocation(), () -> mc.particleEngine.addBlockHitEffects(hit.getBlockPos(), hit));
            return;
        }
        var world = SkyesightVisualWorldManager.get(miningLink.id());
        if (world == null || world.level() != miningLevel) return;
        var pos = hit.getBlockPos();
        var state = miningLevel.getBlockState(pos);
        if (state.getRenderShape() == RenderShape.INVISIBLE || !state.shouldSpawnTerrainParticles()) return;
        // ParticleEngine.crack, against the watched level instead of the engine's own.
        var box = state.getShape(miningLevel, pos).bounds();
        var side = hit.getDirection();
        var random = miningLevel.random;
        double x = pos.getX() + random.nextDouble() * (box.maxX - box.minX - .2) + .1 + box.minX;
        double y = pos.getY() + random.nextDouble() * (box.maxY - box.minY - .2) + .1 + box.minY;
        double z = pos.getZ() + random.nextDouble() * (box.maxZ - box.minZ - .2) + .1 + box.minZ;
        switch (side) {
            case DOWN -> y = pos.getY() + box.minY - .1;
            case UP -> y = pos.getY() + box.maxY + .1;
            case NORTH -> z = pos.getZ() + box.minZ - .1;
            case SOUTH -> z = pos.getZ() + box.maxZ + .1;
            case WEST -> x = pos.getX() + box.minX - .1;
            case EAST -> x = pos.getX() + box.maxX + .1;
        }
        try (var ignored = SecondaryParticleCapture.push(world.level(), world.particles())) {
            mc.particleEngine.add(new TerrainParticle(miningLevel, x, y, z, 0, 0, 0, state, pos)
                    .updateSprite(state, pos).setPower(.2f).scale(.6f));
        }
    }

    private static void stopMining() {
        var mc = Minecraft.getInstance();
        if (mining != null && miningLevel != null && mc.player != null && mc.gameMode != null) {
            try (var ignored = PortalInteractionContext.open(mc.player, miningLevel, miningLink)) {
                mc.gameMode.stopDestroyBlock();
            }
        }
        mining = null;
        miningLink = null;
        miningLevel = null;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        selected = null;
        selectedLevel = null;
        mining = null;
        miningLevel = null;
        miningLink = null;
        sequence = 0;
        if (overlayBuffer != null) {
            overlayBuffer.close();
            overlayBuffer = null;
        }
    }

    /** Outlines the block the player is aiming at through this scene's portal. */
    public static void renderOutline(SecondarySceneFrame scene) {
        var ray = selected;
        if (ray == null || ray.chain().isEmpty() || !ray.chain().getFirst().portal().equals(scene.viewId())
                || !(ray.hit() instanceof BlockHitResult hit) || ray.end() != SkyesightPortalRaycast.End.HIT) return;
        var mc = Minecraft.getInstance();
        var pos = hit.getBlockPos();
        var state = scene.level().getBlockState(pos);
        var camera = scene.view().camera().getPosition();
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var model = RenderSystem.getModelViewStack();
        model.pushMatrix();
        try {
            model.set(scene.view().modelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(scene.view().projectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            var stack = new PoseStack();
            if (overlayBuffer == null) overlayBuffer = new ByteBufferBuilder(4096);
            var lines = RenderType.lines();
            var outline = new BufferBuilder(overlayBuffer, lines.mode(), lines.format());
            PortalOutlineInvoker.skyesight$shape(stack, outline,
                    state.getShape(scene.level(), pos, CollisionContext.of(mc.player)),
                    pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z, 0, 0, 0, .4f);
            var outlineMesh = outline.build();
            if (outlineMesh != null) lines.draw(outlineMesh);

        } finally {
            model.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, sorting);
        }
    }

}
