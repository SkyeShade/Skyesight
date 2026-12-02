# Skyesight lite

Skyesight lite gives Minecraft see-through portals. A portal is a window: you look into it and see another
place, in the same dimension or a different one, with live terrain, entities, particles, sky and lighting.
Nothing crosses. Players, mobs, items and projectiles pass through the plane as if it weren't there. By default
you can't hit, mine, place or open anything through it either; a pair or region can opt in to that.

Full Skyesight is the same renderer plus gameplay: walking through portals and collision against the far side.
Lite keeps the rendering and drops traversal, so it's a smaller, simpler dependency for mods that only need
windows. The renderer and the streaming code are the
same; lite is built from full Skyesight 1.1.7.

## Versions

- Minecraft 1.21.1, NeoForge 21.1.228 or newer.
- Works without Sodium, and with Sodium 0.6.x (0.6.13) or 0.8.x (0.8.13, with Iris 1.8): the mixin plugin picks
  the hook for whichever Sodium is loaded.
- Client and server both need it, and the server's copy must be lite too. Lite's network protocol is
  `21-lite`, so a lite client won't connect to a full Skyesight server or the other way round.

## Depending on it

The mod id is `skyesight` and the jar is `skyesight-<version>.jar`. There's no public Maven repository, so
either drop the jar into your project or publish it to a local repository.

With the jar in your project's `libs/`:

```groovy
dependencies {
    implementation files("libs/skyesight-1.2.0-lite.jar")
}
```

To bundle it with Jar-in-Jar, give the file a coordinate first:

```groovy
repositories {
    flatDir { dirs 'libs'; content { includeModule('com.skyeshade', 'skyesight') } }
}
dependencies {
    implementation files("libs/skyesight-1.2.0-lite.jar")
    jarJar("com.skyeshade:skyesight:1.2.0-lite") { version { strictly "[1.2.0-lite]" } }
}
```

Running `./gradlew publish` in this repository writes a Maven layout to `repo/`, which you can add as a
`maven { url = ... }` repository instead.

Everything you're meant to call is in `com.skyeshade.skyesight.api` (both sides) and
`com.skyeshade.skyesight.api.client` (client only). `com.skyeshade.skyesight.api.internal` is not API.

## Quick start

These snippets are compiled by `ReadmeQuickStartTest`, so they match the real API.

### A pair

A pair is two endpoints that look into each other. Register it on the server thread; every client that comes
near either endpoint sees the other side.

```java
UUID id = UUID.fromString("6f1c2a52-8d39-4c1e-9a0e-3b2f7d1c5e00");
PortalDefinition window = PortalDefinition.builder(id)
        .endpointA(PortalEndpoint.of("garden", Level.OVERWORLD, new Vec3(100.5, 66.5, 200.5), Direction.NORTH, 2, 3))
        .endpointB(PortalEndpoint.of("cavern", Level.NETHER, new Vec3(12.5, 71.5, 25.5), Direction.SOUTH, 2, 3))
        .build();
SkyesightPortalApi.register(server, window);
```

Each endpoint is a 2 by 3 block rectangle. `facing` is the direction you look when you look into it, so the
garden endpoint above is seen from its south side, looking north. Stand in front of one endpoint and you see
out of the front of the other. Both sides of each endpoint work by default.

### A window in a wall

Set into a wall, the back of an endpoint would draw inside the blocks. Make it one-sided:

```java
PortalDefinition wall = window.toBuilder()
        .sides(PortalSidedness.FRONT_ONLY)
        .build();
SkyesightPortalApi.update(server, wall);
```

### A shaped opening

An aperture is a grid stretched over the endpoint rectangle. `#` is open, `.` is closed.

```java
PortalDefinition round = window.toBuilder()
        .aperture(PortalAperture.grid(
                ".###.",
                "#####",
                "#####",
                "#####",
                ".###."))
        .build();
```

### A texture-shaped opening

An aperture can follow a texture instead: pixels with any alpha are open. Each client loads it from its own
resources, so a resource pack that reshapes the texture reshapes the opening, and an animated texture uses its
first frame.

```java
PortalDefinition oval = window.toBuilder()
        .aperture(PortalAperture.texture(ResourceLocation.parse("mymod:block/portal_mask")))
        .build();
```

If only the client knows which texture to use (it's picked by a client-side variant, say), register any key in
your namespace on the server and turn it into a texture on the client:

```java
SkyesightApertureTextures.register("mymod", key -> MyVariants.maskFor(key));
```

### Floors and ceilings

`PortalEndpoint.onSurface` places an endpoint flat on a wall, floor or ceiling: the direction its front faces
(out of the surface) and the direction its top edge points.

```java
PortalEndpoint floor = PortalEndpoint.onSurface("blue", Level.OVERWORLD, new Vec3(4.5, 64.01, 7.0),
        Direction.UP, Direction.NORTH, 1, 2);
```

### Entity splicing

With splicing on, an entity that pokes through an endpoint shows its far half coming out of the other one, and
the half past the plane is hidden where it really is. It's purely visual and off by default.

```java
PortalDefinition spliced = window.toBuilder()
        .entitySplicing(true)
        .build();
```

### Reaching through

A pair or region can let players act on what they see through it. `ENTITIES` lets them attack and right-click
entities on the far side; `FULL` adds mining, placing, using blocks and opening containers.

```java
PortalDefinition shop = window.toBuilder()
        .interaction(PortalInteraction.FULL)
        .build();
```

It's off (`NONE`) by default. The server decides everything: the client only says what it wants to do, and the
server traces the ray again from the player's real eye and checks reach, that it went through exactly that one
portal at its current revision, the interaction level, the world border and protection (spawn protection and
claims) before doing anything.

### A horizontal region

A region is a large flat opening, like a stretch of Overworld floor at y=60 that looks down into the Nether at
y=100. Clients only draw a window of it around themselves, so it can be as long as you like.

```java
var flat = new Quaternionf().rotateX((float) Math.PI / 2);
PortalRegionDefinition floor = new PortalRegionDefinition(
        ResourceLocation.fromNamespaceAndPath("mymod", "nether_floor"),
        new PortalRegionFrame(Level.OVERWORLD, new Vec3(0, 60, 0), flat),
        new PortalRegionFrame(Level.NETHER, new Vec3(0, 100, 0), new Quaternionf(flat).rotateY((float) Math.PI)),
        PortalRegionShape.rectangle(-64, -64, 64, 64),
        PortalSidedness.BACK_ONLY,
        true,
        64, 8, 4);
SkyesightPortalRegionApi.register(server, floor);
```

The rotated frame lays the plane flat with its normal pointing down, so `BACK_ONLY` means it's seen from above.
The last three numbers are how close a viewer has to be before it streams (blocks), the terrain radius and the
entity radius (chunks). [docs/portal-regions.md](docs/portal-regions.md) explains the rest.

## Performance and compatibility

Views of portals that are off screen or farther than `portalRenderDistanceBlocks` (64 by default) aren't drawn.
Both settings are in `config/skyesight-client.toml`; `enablePortalFrustumCulling` is on by default since 1.2.0-lite,
but a config file written by an older version keeps `false` until you change it.

Lite runs without Sodium, with Sodium 0.6 or 0.8, and with Iris (tested on 1.8.14). With an Iris shader pack
active, the world outside keeps the pack and portal views show the far side with vanilla lighting: Skyesight draws
them after the pack's final pass with Iris switched to its vanilla pipeline for that moment, through reflection on
Iris internals. If those internals change, views fall back to a flat colour and a warning is logged.

## Persistence

Registrations last for one server session. Skyesight saves nothing, so keep your definitions in your own saved
data and register them again when the server starts. Registering an unchanged definition does nothing, so it's
safe to do on every load.

```java
@SubscribeEvent
static void onServerStarted(ServerStartedEvent event) {
    for (PortalDefinition definition : MyPortals.saved(event.getServer()))
        SkyesightPortalApi.register(event.getServer(), definition);
}
```

Pick pair UUIDs that stay the same across restarts, for example `UUID.nameUUIDFromBytes` over something stable
like a structure position. Client views are rebuilt from the server's registrations when a player joins.

## In-game commands

All server commands need permission level 2.

- `/skyesightpair a` and `/skyesightpair b` drop a 2 by 3 endpoint where you stand, open on both sides. After
  `b` you have a pair; one pair per player.
- `/skyesightpair splicing <true|false>` switches entity splicing on your pair, `/skyesightpair interaction
  <none|entities|full>` sets what you can do through it, and `/skyesightpair remove` removes it.
- `/skyesightregion horizontal <length> <destination> <destinationY>` makes a test region four blocks under you:
  a strip `length` blocks long and 48 wide along X, showing `destination` at `destinationY`. Look down at it.
- `/skyesightregion configure <visibleSize> <warmMargin>` changes its window, `/skyesightregion splicing
  <true|false>` its splicing, `/skyesightregion interaction <none|entities|full>` its interaction, and
  `/skyesightregion remove` removes it.
- `/skyesightregionstatus` (client) lists the region windows your client is drawing, and
  `/skyesightwarmupstatus` shows the server's chunk streaming.
- `/skyesightclient debug portal-entity-pool status`, `/skyesightclient debug multipart-entities status` and
  `/skyesightclient debug particle-watch-block <viewId> <x> <y> <z>` (or `clear`) are client commands for
  looking into what a view is streaming.

Two debug items, `skyesight:debug_portal_stick` and `skyesight:masked_portal_debug_stick` (use `/give`), place
local test portals by clicking two blocks. They only work in singleplayer and aren't saved.

## Building from source

You need JDK 21.

```
./gradlew build        # compiles and runs the unit and architecture tests
./gradlew runClient    # a dev client; Sodium and Iris are on its classpath
./gradlew runServer    # a dev server; accept the EULA in run/eula.txt first
```

The jar lands in `build/libs/`. The `devbridge` source set holds actions for MCDevBridge, Skyesight's in-game
test harness, and only compiles when `../MCDevBridge/build/libs/mcdevbridge-1.0.0.jar` exists; it never goes in
the jar.

## More

- [docs/portal-pairs.md](docs/portal-pairs.md): endpoints, sides, apertures, render settings, splicing,
  interaction.
- [docs/portal-regions.md](docs/portal-regions.md): frames, shapes, windows and radii.
- [docs/views-and-cameras.md](docs/views-and-cameras.md): rendering the world into a texture, and frozen entity
  visuals.
- [docs/migrating-from-full.md](docs/migrating-from-full.md): what changes when a mod moves from full Skyesight
  to lite.
