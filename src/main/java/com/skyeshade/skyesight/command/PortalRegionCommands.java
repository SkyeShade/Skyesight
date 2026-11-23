package com.skyeshade.skyesight.command;

import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.*;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Operator-only fixture. Creates no terrain or entities. */
@EventBusSubscriber(modid=Skyesight.MODID)
public final class PortalRegionCommands {
    private static final ResourceLocation ID=ResourceLocation.parse("skyesight:debug_region");
    private PortalRegionCommands() {}
    @SubscribeEvent public static void register(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("skyesightwarmupstatus").requires(s->s.hasPermission(2))
                .executes(c->{c.getSource().sendSuccess(()->Component.literal(
                        com.skyeshade.skyesight.server.SkyesightServerChunkLoader.status()),false);return 1;}));
        e.getDispatcher().register(Commands.literal("skyesightregion").requires(s->s.hasPermission(2))
                .then(Commands.literal("remove").executes(c->{SkyesightPortalRegionApi.remove(c.getSource().getServer(),ID);return 1;}))
                .then(Commands.literal("interaction")
                        .then(Commands.literal("none").executes(c->regionInteraction(c.getSource(),PortalInteraction.NONE)))
                        .then(Commands.literal("entities").executes(c->regionInteraction(c.getSource(),PortalInteraction.ENTITIES)))
                        .then(Commands.literal("full").executes(c->regionInteraction(c.getSource(),PortalInteraction.FULL))))
                .then(Commands.literal("splicing")
                        .then(Commands.argument("enabled",com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes(c->{
                            var server=c.getSource().getServer();
                            var d=SkyesightPortalRegionApi.get(server,ID);
                            if(d==null){c.getSource().sendFailure(Component.literal("Create a debug region first"));return 0;}
                            boolean enabled=com.mojang.brigadier.arguments.BoolArgumentType.getBool(c,"enabled");
                            SkyesightPortalRegionApi.update(server,d.withEntitySplicing(enabled));
                            c.getSource().sendSuccess(()->Component.literal("Region entity splicing "+(enabled?"on":"off")),false);return 1;
                        })))
                .then(Commands.literal("configure")
                        .then(Commands.argument("visibleSize",IntegerArgumentType.integer(32,2016))
                                .then(Commands.argument("warmMargin",IntegerArgumentType.integer(16,1008)).executes(c->{
                                            var server=c.getSource().getServer();
                                            var d=SkyesightPortalRegionApi.get(server,ID);
                                            if(d==null){c.getSource().sendFailure(Component.literal("Create a debug region first"));return 0;}
                                            int margin=IntegerArgumentType.getInteger(c,"warmMargin");
                                            var windows=new PortalRegionWindowSettings(IntegerArgumentType.getInteger(c,"visibleSize"),margin,Math.min(16,margin-16),8);
                                            SkyesightPortalRegionApi.update(server,new PortalRegionDefinition(d.id(),d.source(),d.destination(),d.shape(),d.sidedness(),
                                                    d.bidirectional(),d.activationDistance(),Math.max(d.renderRadiusChunks(),windows.minimumChunkRadius()),d.entityRadiusChunks(),
                                                    d.simulationRadiusChunks(),windows,d.entitySplicing(),d.interaction()));
                                            c.getSource().sendSuccess(()->Component.literal("Region window="+windows),false);return 1;
                                        }))))
                .then(Commands.literal("horizontal")
                        .then(Commands.argument("length",IntegerArgumentType.integer(16,20000))
                                .then(Commands.argument("destination",DimensionArgument.dimension())
                                        .then(Commands.argument("destinationY",com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(-2048,2048)).executes(c->{
                                            var source=c.getSource(); var origin=source.getPosition().add(0,-4,0);
                                            int length=IntegerArgumentType.getInteger(c,"length");
                                            // U=X, V=Z, normal=-Y. Opposed destination frame cancels the canonical half-turn.
                                            var rotation=new Quaternionf().rotateX((float)Math.PI/2);
                                            var a=new PortalRegionFrame(source.getLevel().dimension(),origin,rotation);
                                            var b=new PortalRegionFrame(DimensionArgument.getDimension(c,"destination").dimension(),
                                                    new Vec3(origin.x,com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c,"destinationY"),origin.z),
                                                    new Quaternionf(rotation).rotateY((float)Math.PI));
                                            SkyesightPortalRegionApi.register(source.getServer(),new PortalRegionDefinition(ID,a,b,
                                                    PortalRegionShape.rectangle(-length/2,-24,(length+1)/2,24),PortalSidedness.BACK_ONLY,
                                                    true,64,8,4));
                                            source.sendSuccess(()->Component.literal("Horizontal region: "+length+" x 48, source Y="+origin.y
                                                    +", visible aperture 128 x 128."),false); return 1;
                                        }))))));
    }
    private static int regionInteraction(net.minecraft.commands.CommandSourceStack source,PortalInteraction interaction) {
        var d=SkyesightPortalRegionApi.get(source.getServer(),ID);
        if(d==null){source.sendFailure(Component.literal("Create a debug region first"));return 0;}
        SkyesightPortalRegionApi.update(source.getServer(),d.withInteraction(interaction));
        source.sendSuccess(()->Component.literal("Region interaction "+interaction.name().toLowerCase(java.util.Locale.ROOT)),false);
        return 1;
    }
}
