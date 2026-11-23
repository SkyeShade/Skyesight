# Migrating from full Skyesight

This lists what a mod built against full Skyesight has to change to build and run against lite. Fraghalma is the
worked example: it uses portals, camera views and frozen entity visuals, so it touches most of what changed. The
file names below are Fraghalma's.

## Before you start

- Lite is based on full Skyesight 1.1.7. If you're on 1.1.8 for Sodium 0.8, lite doesn't run on Sodium 0.8 yet;
  stay on Sodium 0.6.
- The jar is `skyesight-1.1.7-lite.jar` and the mod id is still `skyesight`. Server and clients all need lite:
  the network protocol is `19-lite` and won't talk to full Skyesight.
- Nothing crosses in lite. If your design relies on players walking through a portal, lite won't do that for
  you; you'd have to move them yourself, for example with your own trigger and `teleportTo`. Fraghalma's Decay
  gameplay portals become windows.
- Acting through a window is opt-in. Full Skyesight let players mine and use blocks through traversable
  portals; in lite that's `interaction(PortalInteraction.FULL)` on the pair (section 5).

## 1. PortalBehavior is gone

There's only one behaviour now, so the enum and everything that took it is removed:
`PortalBehavior`, `PortalDefinition.Builder.behavior(...)`, `PortalPairSettings.behavior()`,
`PortalPairSettings.of(PortalBehavior)`, `PortalPairSettings.withBehavior(...)`,
`PortalRegionDefinition.behavior()` and `PortalRegionDefinition.withBehavior(...)`. The region constructor that
took a behaviour lost that argument.

In Fraghalma, `worldgen/mirror/structure/portal/DecayPortalDescriptor.java` builds its pair like this:

```java
return PortalDefinition.builder(pairId()).endpointA(a).endpointB(b)
        .settings(PortalPairSettings.defaults()
                .withRenderSettings(render, render).withSourceTag("fraghalma_decay_portal"))
        .behavior(PortalBehavior.TRAVERSABLE)
        .directionality(PortalDirectionality.TWO_WAY)
        .sides(PortalSidedness.BOTH, PortalSidedness.BOTH)
        .aperture(APERTURE).build();
```

Delete the `.behavior(...)` line and the `PortalBehavior` import. Everything else in that method compiles as is.
`DecayPortalDefinitionTest` asserts `definition.settings().behavior()`; drop that assertion and its import.

If you wanted splicing, the closest thing to "entities half through a portal", add `.entitySplicing(true)`.

## 2. Client-only API moved to api.client

Classes that only exist on the client moved from `com.skyeshade.skyesight.api` to
`com.skyeshade.skyesight.api.client`, so a dedicated server never loads them:

| Class | Fraghalma files that import it |
|---|---|
| `FrozenEntityVisual` | `SeverPieces`, `DecayCrumble`, `EntityRemnants`, `ShadowGhosts`, `SizzleGhosts`, `LanzaGhosts` |
| `SkyesightEntitySliceApi` | `SeverPieces`, `CodexNulls`, `EntityRemnants`, `ShadowGhosts`, `SizzleGhosts`, `LanzaGhosts` |
| `SkyesightCameraApi` | `client/arcanelens/ArcaneLensSkyesightView` |
| `SkyesightCameraView` | `client/arcanelens/ArcaneLensSkyesightView` |
| `SkyesightViewOutput` | `client/arcanelens/ArcaneLensSkyesightView` |
| `SkyesightApi`, `SkyesightViewHandle` | not used |

The fix is the import line:

```java
import com.skyeshade.skyesight.api.client.FrozenEntityVisual;
import com.skyeshade.skyesight.api.client.SkyesightEntitySliceApi;
```

`ClipSide`, `SkyesightClipPlane`, `SliceRenderOptions`, `SkyesightViewRenderOptions`, `SkyesightViewSpec`,
`SkyesightViewCamera`, `SkyesightRenderMode` and `SkyesightServerCameraApi` stay in `api`, so the rest of
Fraghalma's imports don't change. A file that uses `import com.skyeshade.skyesight.api.*;` and a moved class
needs `import com.skyeshade.skyesight.api.client.*;` as well.

The method calls in those files keep working: `SkyesightCameraApi.create/get/destroy`, `setCamera`, `resize`,
`render`, `output().colorTextureId()`, `SkyesightEntitySliceApi.capture` and every `FrozenEntityVisual.render`
and `renderHalves` overload are unchanged. One difference: `SkyesightCameraApi.create` closes and replaces an open
view with the same id, so keep looking it up with `get` first, as `ArcaneLensSkyesightView` already does.

## 3. Skyesight.api() is SkyesightApi.get()

`Skyesight.api()` lived on the mod class and made a dedicated server load client code. Use
`com.skyeshade.skyesight.api.client.SkyesightApi.get()` instead. Fraghalma doesn't call it.

## 4. The string-id portal API is gone

`SkyesightPortalApi` used to have a second, client-side API keyed by string ids: `registerPortal(...)` and
`registerPortalPair(String, ...)` with their render-enabled, paired-id, source-tag and replace flags, plus
`removePortal`, `removePortalOrPair`, `removePortalPair(String, String)`, `disablePortal`, `disablePortalOrPair`,
`getPortal`, `getAllPortals`, `containsPortal`, `clearPortalsBySource` and `parseId`. The server overloads
`registerPortalPair(server, UUID, ...)` and `removePortalPair(server, UUID)` went too.

What's left is the `PortalDefinition` path:

```java
SkyesightPortalApi.register(server, definition);
SkyesightPortalApi.update(server, definition);
SkyesightPortalApi.get(server, id);        // definition or null
SkyesightPortalApi.remove(server, id);
SkyesightPortalApi.portalDirectionId(id, fromA);
```

`DecayGameplayPortals` already uses exactly these, so it doesn't change. If you used `registerPortalPair(server,
id, a, b, settings)`, build a `PortalDefinition` with the same parts and call `register`.

`RegisteredPortalView`, `SkyesightPortalRegistry`, `PortalRegistrationResult` and `PortalCachePolicy` moved to
`com.skyeshade.skyesight.api.internal`. That package isn't API; if you read the registry for something, tell us
what you need.

## 5. Removed with crossing, and interaction as a setting

These only made sense with traversal and don't exist in lite: `SkyesightPortalGameplayApi`,
`SkyesightTransitionApi`, `SkyesightTransition`, the traversal debug stick and `PortalCollisionMath`.

In full Skyesight, interaction came with `PortalBehavior.TRAVERSABLE`. In lite it's its own setting,
`PortalInteraction`, on pairs and regions: `NONE` (the default), `ENTITIES` or `FULL`. The server-side checks
are the same as in full Skyesight. If the Decay portals should keep letting players mine through them, add
`.interaction(PortalInteraction.FULL)` where `.behavior(...)` was. `SkyesightPortalRaycast` and
`SkyesightServerPortalRays` still exist but moved to `com.skyeshade.skyesight.api.internal`, which isn't API.

## 6. Smaller changes

- `SkyesightPortalRegionApi.get` returns the definition or null instead of an `Optional`.
- `PortalEndpoint` lost its constructors without a dimension or size and `width(float)`/`height(float)`. Use
  `PortalEndpoint.of(...)` or `size(width, height)`.
- `PortalRenderSettings.defaultsAutoStencil()` and `defaults(int)` are gone; use `defaults()`, and
  `withStencilRef(int)` if you really manage stencil refs. The 13-argument constructor Fraghalma uses is still
  there.
- `SkyesightViewHandle` lost `renderNow`, `outputTarget` and `colorTextureId`; `render`, `textureTarget` and
  `output().colorTextureId()` do the same.
- `SkyesightViewSpec` lost its constructor without render options; pass `SkyesightViewRenderOptions.defaults()`.
- `PortalStencilMask` lost two constructors; use its `alphaBinary`, `aperture` and `rectangles` factories.
- The client debug reports moved to `/skyesightclient debug ...`.

## Internal classes

`SeverPieces` uses `com.skyeshade.skyesight.client.render.slice.EntityClipContext` directly. That class still
exists in lite, unchanged, but it was never API and can change. If it's needed, it's worth asking for a public
equivalent in `api.client`.

## Checklist for Fraghalma

1. Point the build at `skyesight-1.1.7-lite.jar` (Fraghalma's `libs/` and `skyesight_version`), and use Sodium
   0.6 in dev runs.
2. Change the moved imports in the 8 client files listed above.
3. Remove `.behavior(PortalBehavior.TRAVERSABLE)` from `DecayPortalDescriptor` and the behaviour assertion from
   `DecayPortalDefinitionTest`.
4. Decide what the Decay portals should do now that they don't carry players, and whether they need
   `.interaction(PortalInteraction.FULL)`.
