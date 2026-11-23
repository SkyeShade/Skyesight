package com.skyeshade.skyesight.server.portal;

import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.network.SkyesightPortalRegionPayload;
import com.skyeshade.skyesight.server.SkyesightRemoteViewLifecycleHandler;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

@EventBusSubscriber(modid=Skyesight.MODID)
public final class PortalRegionManager {
    private static final Map<ResourceLocation,SkyesightPortalRegionPayload> DEFINITIONS=new LinkedHashMap<>();
    private static long revision;
    private PortalRegionManager() {}
    private static void check(MinecraftServer server) {
        if(!server.isSameThread()) throw new IllegalStateException("Portal regions require the server thread");
    }
    public static Optional<PortalRegionDefinition> get(MinecraftServer server,ResourceLocation id) {
        check(server); var p=DEFINITIONS.get(id); return Optional.ofNullable(p==null?null:p.definition());
    }
    public static void put(MinecraftServer server,PortalRegionDefinition d) {
        check(server);
        if(server.getLevel(d.source().dimension())==null || server.getLevel(d.destination().dimension())==null)
            throw new IllegalArgumentException("Region dimension unavailable");
        var old=DEFINITIONS.get(d.id()); if(old!=null && d.equals(old.definition())) return;
        retire(server,d.id());
        var p=new SkyesightPortalRegionPayload(d.id(),++revision,d); DEFINITIONS.put(d.id(),p);
        PacketDistributor.sendToAllPlayers(p);
    }
    public static void remove(MinecraftServer server,ResourceLocation id) {
        check(server); if(DEFINITIONS.remove(id)==null) return;
        retire(server,id); PacketDistributor.sendToAllPlayers(new SkyesightPortalRegionPayload(id,++revision,null));
    }
    private static void retire(MinecraftServer server,ResourceLocation id) {
        for(var player:server.getPlayerList().getPlayers()) for(boolean reverse:new boolean[]{false,true})
            SkyesightRemoteViewLifecycleHandler.removeView(player,SkyesightPortalRegionPayload.viewId(id,reverse));
    }
    public static PortalRegionDefinition forView(ResourceLocation id) {
        for(var p:DEFINITIONS.values()) for(boolean reverse:new boolean[]{false,true})
            if(SkyesightPortalRegionPayload.viewId(p.id(),reverse).equals(id)) return p.definition();
        return null;
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if(e.getEntity() instanceof ServerPlayer player) DEFINITIONS.values().stream()
                .sorted(Comparator.comparingLong(SkyesightPortalRegionPayload::revision))
                .forEach(p->PacketDistributor.sendToPlayer(player,p));
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent e) { DEFINITIONS.clear(); revision=0; }
}
