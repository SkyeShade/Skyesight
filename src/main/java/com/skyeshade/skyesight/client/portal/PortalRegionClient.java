package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import com.skyeshade.skyesight.api.internal.*;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.network.SkyesightPortalRegionPayload;
import com.skyeshade.skyesight.client.portal.PortalRegionWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import java.util.*;

/** One local aperture and one scene/streaming lease per active direction, never one per tile. */
@EventBusSubscriber(modid=Skyesight.MODID,value=Dist.CLIENT)
public final class PortalRegionClient {
    private static final Map<ResourceLocation,SkyesightPortalRegionPayload> DEFINITIONS=new LinkedHashMap<>();
    private static final Map<ResourceLocation,PortalRegionDefinition> REVERSED=new HashMap<>();
    private static final Map<ResourceLocation,PortalRegionWindow> WINDOWS=new HashMap<>();
    private static final Map<ResourceLocation,net.minecraft.world.level.ChunkPos> STREAM_CENTERS=new HashMap<>();
    public static net.minecraft.world.level.ChunkPos streamCenter(ResourceLocation id,net.minecraft.world.level.ChunkPos fallback) {
        return STREAM_CENTERS.getOrDefault(id,fallback);
    }
    public static float renderWidth(PortalEndpoint endpoint) { var w=renderWindow(endpoint);return w==null?endpoint.width():w.visibleSize(); }
    public static float renderHeight(PortalEndpoint endpoint) { var w=renderWindow(endpoint);return w==null?endpoint.height():w.visibleSize(); }
    public static boolean exactSeam(PortalEndpoint endpoint) { return renderWindow(endpoint)!=null && Math.abs(com.skyeshade.skyesight.api.internal.PortalTraversalMath.normal(endpoint).y)>1-1e-6; }
    private static PortalRegionWindow renderWindow(PortalEndpoint endpoint) {
        for(var e:WINDOWS.entrySet()) if(endpoint.id().equals(e.getKey().toString()) || endpoint.id().equals(e.getKey()+"/target"))return e.getValue();
        return null;
    }
    private static long lastRevision;
    public static PortalRegionDefinition definition(ResourceLocation view) {
        for(var p:DEFINITIONS.values()) {
            if(SkyesightPortalRegionPayload.viewId(p.id(),false).equals(view)) return p.definition();
            if(SkyesightPortalRegionPayload.viewId(p.id(),true).equals(view)) return REVERSED.get(p.id());
        }
        return null;
    }
    /** A region view streams and renders its own radius; any other view keeps the caller's. */
    public static int renderRadius(ResourceLocation view, int independentRadius) {
        var region=definition(view);
        return region!=null ? region.renderRadiusChunks() : independentRadius;
    }
    private PortalRegionClient() {}
    public static boolean anyInteraction() {
        for(var p:DEFINITIONS.values()) if(p.definition()!=null && p.definition().interaction()!=PortalInteraction.NONE) return true;
        return false;
    }
    /** Region directions with interaction on, whose source is in {@code dimension}. Same ids and revisions as the server's. */
    public static void interactionLinks(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
            List<com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast.Link> out) {
        for(var p:DEFINITIONS.values()) {
            var d=p.definition();
            if(d==null || d.interaction()==PortalInteraction.NONE) continue;
            var forward=SkyesightPortalRegionPayload.viewId(p.id(),false);var backward=SkyesightPortalRegionPayload.viewId(p.id(),true);
            if(d.source().dimension().equals(dimension))
                out.add(com.skyeshade.skyesight.api.internal.PortalRegionAperture.link(d,forward,backward,p.revision()));
            var reversed=REVERSED.get(p.id());
            if(reversed!=null && reversed.source().dimension().equals(dimension))
                out.add(com.skyeshade.skyesight.api.internal.PortalRegionAperture.link(reversed,backward,forward,p.revision()));
        }
    }
    public static boolean anySplicing() {
        for(var p:DEFINITIONS.values()) if(p.definition()!=null && p.definition().entitySplicing()) return true;
        return false;
    }
    /** Region directions in {@code dimension} with splicing on. A one-way region's return is an exit only. */
    public static void spliceLinks(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,boolean includeExits,
            List<com.skyeshade.skyesight.client.render.entity.PortalSpliceLink> out) {
        for(var p:DEFINITIONS.values()) {
            var d=p.definition();
            if(d==null || !d.entitySplicing()) continue;
            var forward=SkyesightPortalRegionPayload.viewId(p.id(),false);var backward=SkyesightPortalRegionPayload.viewId(p.id(),true);
            if(d.source().dimension().equals(dimension))
                out.add(com.skyeshade.skyesight.client.render.entity.PortalSpliceLink.region(d,forward,backward));
            var reversed=REVERSED.get(p.id());
            if(reversed==null && includeExits) reversed=d.reversed();
            if(reversed!=null && reversed.source().dimension().equals(dimension))
                out.add(com.skyeshade.skyesight.client.render.entity.PortalSpliceLink.region(reversed,backward,forward));
        }
    }
    public static void receive(SkyesightPortalRegionPayload p) {
        // Ordered connection plus sorted login replay needs only one revision fence, no retained tombstones.
        if(p.revision()<=lastRevision) return;
        lastRevision=p.revision();
        for(boolean reverse:new boolean[]{false,true}) remove(SkyesightPortalRegionPayload.viewId(p.id(),reverse));
        if(p.definition()==null) DEFINITIONS.remove(p.id()); else DEFINITIONS.put(p.id(),p);
        REVERSED.remove(p.id());
        if(p.definition()!=null && p.definition().bidirectional()) REVERSED.put(p.id(),p.definition().reversed());
        var faces=new java.util.ArrayList<PortalRegionDefinition>();
        for(var entry:DEFINITIONS.values()) { faces.add(entry.definition()); faces.add(entry.definition().reversed()); }
        PortalSeamFaces.update(faces);
        com.skyeshade.skyesight.client.render.entity.PortalSpliceLinks.invalidate();
        PortalInteractionLinksClient.invalidate();
        var mc=Minecraft.getInstance(); if(mc.level!=null)mc.levelRenderer.allChanged();
    }
    private static void remove(ResourceLocation id) {
        WINDOWS.remove(id); SkyesightPortalRegistry.remove(id);
        STREAM_CENTERS.remove(id);
    }
    public static PortalSidedness sides(ResourceLocation id) {
        for(var p:DEFINITIONS.values()) if(p.definition()!=null)
            for(boolean r:new boolean[]{false,true}) if(SkyesightPortalRegionPayload.viewId(p.id(),r).equals(id)) return p.definition().sidedness();
        return null;
    }
    /** Called once before the main world's mask pass, never while rendering a secondary world. */
    public static void update() {
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null) return;
        var camera=mc.gameRenderer.getMainCamera().getPosition();
        for(var p:DEFINITIONS.values()) {
            if(p.definition()==null) continue;
            for(boolean reverse:new boolean[]{false,true}) {
                var d=reverse?REVERSED.get(p.id()):p.definition(); var id=SkyesightPortalRegionPayload.viewId(p.id(),reverse);
                if(d==null || !d.source().dimension().equals(mc.level.dimension())) { remove(id); continue; }
                var old=WINDOWS.get(id);
                var window=PortalRegionWindow.at(d,camera,mc.player.getDeltaMovement(),old);
                if(window==null) { remove(id); continue; }
                var center=window.center(d);
                var source=d.source().endpoint(id.toString(),center,64);
                var target=d.destination().endpoint(id+"/target",d.mapPosition(center),64);
                var mask=PortalStencilMask.rectangles(window.rectangles());
                if(old==null) {
                    var settings=new PortalRenderSettings(true,true,0,d.renderRadiusChunks(),d.entityRadiusChunks(),
                            d.renderRadiusChunks(),d.renderRadiusChunks(),true,true,true,true,true,true).withStencilMask(mask);
                    SkyesightPortalRegistry.register(id,source,target,settings,true,null,d.id().toString(),"portal_region",true,false);
                } else SkyesightPortalRegistry.moveRegionWindow(id,source,target,mask);
                WINDOWS.put(id,window);
                STREAM_CENTERS.put(id,new net.minecraft.world.level.ChunkPos(net.minecraft.core.BlockPos.containing(window.mappedWarmCenter(d,camera))));
                // Warm observers even when their aperture is outside the camera frustum. A request with
                // nothing missing renews the existing watch instead of letting its lease expire.
                com.skyeshade.skyesight.client.world.SkyesightClientChunkRequester.requestChunksFor(
                        id, d.destination().dimension(), STREAM_CENTERS.get(id), d.renderRadiusChunks());
            }
        }
    }
    public static Map<ResourceLocation,PortalRegionWindow> windows() { return Map.copyOf(WINDOWS); }
    @SubscribeEvent public static void commands(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent e) {
        e.getDispatcher().register(net.minecraft.commands.Commands.literal("skyesightregionstatus").executes(c -> {
            var mc=Minecraft.getInstance();
            if(mc.player==null) return 0;
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal("Region windows: "+WINDOWS.size()),false);
            WINDOWS.forEach((id,w)-> {
                var view=SkyesightPortalRegistry.get(id);
                mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(id+": cells="+w.activeCells()
                        +" centerUV="+w.centerU()+","+w.centerV()+" generation="+view.generation()
                        +" warmCells="+w.warmCells().size()+" visibleSize="+w.visibleSize()+" warmCenter="+STREAM_CENTERS.get(id)
                        +" terrainRadius="+view.renderSettings().terrainChunkRadius()+" chunks"),false);
            });
            return WINDOWS.size();
        }));
    }
    private static void clear() {
        for(var id:List.copyOf(WINDOWS.keySet())) remove(id);
        STREAM_CENTERS.clear();
        DEFINITIONS.clear();
        PortalSeamFaces.update(List.of());
        com.skyeshade.skyesight.client.render.entity.PortalSpliceLinks.invalidate();
        PortalInteractionLinksClient.invalidate();
        REVERSED.clear();
        lastRevision=0;
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) { clear(); }
}
