package com.skyeshade.skyesight.server.portal;

import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/**
 * Vanilla leaves the acting player out of the sounds and break effects of their own actions, because their client
 * predicts them. A player acting through a portal predicts nothing, so they get them here: sounds moved through the
 * portal to its near side, and for a same-dimension portal the break dust at the real block (the view draws that
 * level's particles). A portal into another dimension already gets its break effect through the remote view.
 */
public final class PortalInteractionEcho {
    private PortalInteractionEcho() {
    }

    /** A sound played on the far side that vanilla kept from {@code except}. */
    public static void sound(ServerLevel level, Player except, double x, double y, double z, Holder<SoundEvent> sound,
                             SoundSource source, float volume, float pitch, long seed) {
        var context = context(level, except);
        if (context == null) return;
        Vec3 near = PortalTraversalMath.position(context.link.target(), context.link.source(), new Vec3(x, y, z));
        ((ServerPlayer) except).connection.send(new ClientboundSoundPacket(sound, source, near.x, near.y, near.z, volume, pitch, seed));
    }

    /** A level event on the far side that vanilla kept from {@code excluded}; only block breaks (2001) matter. */
    public static void levelEvent(ServerLevel level, Player excluded, int id, BlockPos pos, int data) {
        if (id != 2001) return;
        var context = context(level, excluded);
        if (context == null || context.sourceLevel != context.level) return;
        var state = Block.stateById(data);
        if (state.isAir()) return;
        var player = (ServerPlayer) excluded;
        player.connection.send(new ClientboundLevelParticlesPacket(new BlockParticleOption(ParticleTypes.BLOCK, state), false,
                pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, .25F, .25F, .25F, 0F, 32));
        var type = state.getSoundType();
        Vec3 near = PortalTraversalMath.position(context.link.target(), context.link.source(), Vec3.atCenterOf(pos));
        player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(type.getBreakSound()),
                SoundSource.BLOCKS, near.x, near.y, near.z, (type.getVolume() + 1) / 2, type.getPitch() * .8F, player.getRandom().nextLong()));
    }

    /** The context of a player acting through a portal into {@code level}, or null. */
    private static PortalInteractionContext context(ServerLevel level, Player player) {
        if (!(player instanceof ServerPlayer)) return null;
        var context = PortalInteractionContext.forEntity(player);
        return context != null && context.level == level ? context : null;
    }
}
