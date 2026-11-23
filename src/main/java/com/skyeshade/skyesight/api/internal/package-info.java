/**
 * Not API. The portal view registry that rendering works from: server pairs mirrored on the client, region
 * windows, and local debug portals. It sits under api/ because it is built from the API value types and is read
 * by both client and server code; anything here can change without notice. Mods register portals through
 * {@link com.skyeshade.skyesight.api.SkyesightPortalApi} and {@link com.skyeshade.skyesight.api.SkyesightPortalRegionApi}.
 */
package com.skyeshade.skyesight.api.internal;
