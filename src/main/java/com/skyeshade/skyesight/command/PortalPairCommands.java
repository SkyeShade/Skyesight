package com.skyeshade.skyesight.command;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.server.portal.PortalPairManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Operator-only fixture for one server pair per player: {@code a} and {@code b} drop a 2x3 endpoint where the
 * player stands, facing them, {@code splicing} switches entity splicing on that pair, and {@code interaction} sets
 * what can be done through it.
 */
@EventBusSubscriber(modid = Skyesight.MODID)
public final class PortalPairCommands {
    private static final Map<UUID, PortalEndpoint> PENDING_A = new HashMap<>();
    private PortalPairCommands() {}

    @SubscribeEvent public static void register(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("skyesightpair").requires(s -> s.hasPermission(2))
                .then(Commands.literal("a").executes(c -> placeA(c.getSource())))
                .then(Commands.literal("b").executes(c -> placeB(c.getSource())))
                .then(Commands.literal("splicing")
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(c -> splicing(c.getSource(), BoolArgumentType.getBool(c, "enabled")))))
                .then(Commands.literal("interaction")
                        .then(Commands.literal("none").executes(c -> interaction(c.getSource(), PortalInteraction.NONE)))
                        .then(Commands.literal("entities").executes(c -> interaction(c.getSource(), PortalInteraction.ENTITIES)))
                        .then(Commands.literal("full").executes(c -> interaction(c.getSource(), PortalInteraction.FULL))))
                .then(Commands.literal("remove").executes(c -> {
                    var player = c.getSource().getPlayerOrException();
                    PENDING_A.remove(player.getUUID());
                    SkyesightPortalApi.remove(player.server, player.getUUID());
                    c.getSource().sendSuccess(() -> Component.literal("Pair removed."), false);
                    return 1;
                })));
    }

    private static PortalEndpoint here(ServerPlayer player, String id) {
        var feet = player.blockPosition();
        return PortalEndpoint.of(id, player.level().dimension(), new Vec3(feet.getX() + .5, feet.getY() + 1.5, feet.getZ() + .5),
                player.getDirection().getOpposite(), 2, 3);
    }

    private static int placeA(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var a = here(player, "pair_a");
        PENDING_A.put(player.getUUID(), a);
        source.sendSuccess(() -> Component.literal("Pair A: " + a.dimension().location() + " " + a.center()
                + " facing " + a.facing().getName() + ". Now stand at B and run /skyesightpair b."), false);
        return 1;
    }

    private static int placeB(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var a = PENDING_A.remove(player.getUUID());
        var existing = PortalPairManager.definition(player.getUUID());
        if (a == null && existing == null) {
            source.sendFailure(Component.literal("Place A first with /skyesightpair a."));
            return 0;
        }
        var b = here(player, "pair_b");
        var definition = PortalDefinition.builder(player.getUUID())
                .endpointA(a != null ? a : existing.endpointA()).endpointB(b)
                .sides(PortalSidedness.BOTH)
                .entitySplicing(existing != null && existing.settings().entitySplicing())
                .interaction(existing == null ? PortalInteraction.NONE : existing.settings().interaction()).build();
        SkyesightPortalApi.register(player.server, definition);
        source.sendSuccess(() -> Component.literal("Pair created; splicing "
                + (definition.settings().entitySplicing() ? "on" : "off") + ", interaction "
                + definition.settings().interaction().name().toLowerCase(java.util.Locale.ROOT) + "."), false);
        return 1;
    }

    private static int splicing(CommandSourceStack source, boolean enabled) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var existing = PortalPairManager.definition(player.getUUID());
        if (existing == null) {
            source.sendFailure(Component.literal("You have no pair; use /skyesightpair a and b first."));
            return 0;
        }
        SkyesightPortalApi.register(player.server, existing.toBuilder().entitySplicing(enabled).build());
        source.sendSuccess(() -> Component.literal("Entity splicing " + (enabled ? "on" : "off") + "."), false);
        return 1;
    }

    private static int interaction(CommandSourceStack source, PortalInteraction interaction) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var existing = PortalPairManager.definition(player.getUUID());
        if (existing == null) {
            source.sendFailure(Component.literal("You have no pair; use /skyesightpair a and b first."));
            return 0;
        }
        SkyesightPortalApi.register(player.server, existing.toBuilder().interaction(interaction).build());
        source.sendSuccess(() -> Component.literal("Interaction " + interaction.name().toLowerCase(java.util.Locale.ROOT) + "."), false);
        return 1;
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent e) { PENDING_A.clear(); }
}
