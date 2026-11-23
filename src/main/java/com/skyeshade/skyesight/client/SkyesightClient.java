package com.skyeshade.skyesight.client;

import com.skyeshade.skyesight.PortalFirstUseTimeline;
import com.skyeshade.skyesight.Skyesight;
import com.skyeshade.skyesight.client.network.SkyesightClientPayloads;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

@Mod(value = Skyesight.MODID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = Skyesight.MODID, value = Dist.CLIENT)
public class SkyesightClient {
    public SkyesightClient(ModContainer container) {

        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        SkyesightClientPayloads.install();
        PortalFirstUseTimeline.setTickSource(() -> {
            var level = Minecraft.getInstance().level;
            return level == null ? -1L : level.getGameTime();
        });
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        PortalViewCacheInvalidator.register();
    }
}
