package com.skyeshade.skyesight.api.client;

import com.skyeshade.skyesight.api.*;
import com.skyeshade.skyesight.client.view.SkyesightClientApi;

import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Optional;

/**
 * Client-side camera views with the full set of controls. Most mods only need {@link SkyesightCameraApi}.
 * Call on the render thread. Views live until you destroy them or the player leaves the world; nothing is saved.
 */
public interface SkyesightApi {
    /** The API instance. Replaces {@code Skyesight.api()} from full Skyesight. */
    static SkyesightApi get() { return SkyesightClientApi.INSTANCE; }

    /** Creates a view. An open view with the same id is closed and replaced. */
    SkyesightViewHandle createView(SkyesightViewSpec spec);

    /** The view with this id, if it's open. */
    Optional<SkyesightViewHandle> getView(ResourceLocation id);

    /** Closes the view and frees its target. False if there was no such view. */
    boolean destroyView(ResourceLocation id);

    /** Every open view. */
    Collection<? extends SkyesightViewHandle> views();
}