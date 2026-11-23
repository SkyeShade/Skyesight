package com.skyeshade.skyesight.api.client;

import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.view.SkyesightClientApi;

import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Optional;

/** Client-side view API. {@link #get()} replaces the old {@code Skyesight.api()}, which made the server load it. */
public interface SkyesightApi {
    static SkyesightApi get() { return SkyesightClientApi.INSTANCE; }

    SkyesightViewHandle createView(SkyesightViewSpec spec);

    Optional<SkyesightViewHandle> getView(ResourceLocation id);

    boolean destroyView(ResourceLocation id);

    Collection<? extends SkyesightViewHandle> views();
}