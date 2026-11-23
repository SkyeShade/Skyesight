# Portal pairs

A pair is two rectangular endpoints that look into each other. Looking into one shows the world beyond the
other, live. You register pairs on the server and every client draws them; nothing ever crosses.

Everything here is in `com.skyeshade.skyesight.api`.

## Registering

```java
PortalDefinition definition = PortalDefinition.builder(pairId)
        .endpointA(PortalEndpoint.of("a", Level.OVERWORLD, new Vec3(0.5, 65.5, 8.5), Direction.NORTH, 2, 3))
        .endpointB(PortalEndpoint.of("b", Level.END, new Vec3(100.5, 51.5, 0.5), Direction.WEST, 2, 3))
        .build();

SkyesightPortalApi.register(server, definition);   // add or replace
SkyesightPortalApi.get(server, pairId);            // the current definition, or null
SkyesightPortalApi.remove(server, pairId);         // gone from every client
```

Call these on the server thread. `register` throws if either endpoint's dimension doesn't exist on the server.
Registering a definition equal to the current one does nothing, and a changed one replaces it for everyone.
`update` is the same call under a clearer name.

Registrations only last for the server session. Save your definitions yourself and register them again when the
server starts. The pair's UUID is its identity, so keep it stable: `UUID.nameUUIDFromBytes` over a structure
position or a config key works well.

## Endpoints

```java
PortalEndpoint.of(String id, ResourceKey<Level> dimension, Vec3 center, Direction facing, float width, float height)
```

- `center` is the middle of the rectangle. Blocks are 1 wide, so a 2 by 3 portal sitting on the floor at
  y=64 has its center at y=65.5, and on a block grid you'll usually want `.5` in the horizontal axes.
- `facing` is the direction you look when you look into the endpoint. You stand on its front side to do that.
  An endpoint with `Direction.NORTH` is seen from the south, looking north.
- Width and height are in blocks, at most 64 each. The two endpoints don't have to be the same size; the view
  is a rigid transform, so a smaller endpoint just shows a smaller piece of the far side.
- `id` is a label that shows up in logs. It doesn't identify anything.

Stand in front of endpoint A and look into it, and you see out of endpoint B's front, as if you'd walked through
A and come out of B. The same holds the other way round. Endpoints can be in the same dimension, even close to
each other; with recursion on in the client config you'll see portals inside portals.

For tilted endpoints, pass a rotation through the canonical constructor and build it with
`PortalEndpoint.rotationFromYawPitchRoll(yaw, pitch, roll)`. `PortalEndpoint.fromBlockHit(...)` places one flush
against a clicked block face, the way the debug sticks do.

## Sides and directions

Each endpoint is a window from both sides unless you say otherwise.

```java
builder.sides(PortalSidedness.FRONT_ONLY);                              // both endpoints
builder.sides(PortalSidedness.FRONT_ONLY, PortalSidedness.BOTH);       // A, then B
```

Use `FRONT_ONLY` for an endpoint set into a wall, so its back doesn't draw inside the blocks. `BACK_ONLY` is the
mirror image.

Directionality decides which endpoints are windows at all:

```java
builder.directionality(PortalDirectionality.A_TO_B);
```

With `A_TO_B` you can look through A, while B is only where the view comes out and draws nothing itself.
`TWO_WAY` is the default.

Each direction has its own view id, which is handy for keying client-side state:

```java
ResourceLocation throughA = SkyesightPortalApi.portalDirectionId(pairId, true);
```

## Apertures

An aperture is the see-through shape of an endpoint: a grid stretched over its rectangle, rows top to bottom and
columns left to right as seen from the front. `#` is open and `.` is closed.

```java
builder.aperture(PortalAperture.grid(
        "..##..",
        ".####.",
        "######",
        "######"));
```

Grids go up to 64 by 64 and need at least one open cell. `aperture(...)` sets both endpoints and
`apertures(a, b)` sets them separately. The aperture is also the mask the view is drawn through, so the shape
on screen is exactly the grid. The default is `PortalAperture.RECTANGLE`, fully open.

## Render settings

`PortalRenderSettings` controls how much of the far side each direction draws. Start from the defaults and change
what you need:

```java
var cheap = new PortalRenderSettings(true, true, PortalRenderSettings.AUTO_STENCIL_REF,
        4, 2, 4, 4, true, true, true, true, true, true);
builder.settings(PortalPairSettings.defaults().withRenderSettings(cheap, cheap));
```

That constructor takes, in order: enabled, rendersView, stencil ref, terrain radius, entity radius, block entity
radius, block update radius (all radii in chunks), then sky, terrain, translucent, entities, block entities and
particles. The defaults draw everything with 8 chunks of terrain and 4 of entities. Terrain radius is the main
cost knob; a doorway rarely needs more than 4.

Leave the stencil ref at `AUTO_STENCIL_REF`. Don't set a mask in pair render settings: pairs take their mask from
the aperture, and a mask here throws.

`builder.settings(...)` replaces all settings at once, so call it before the other builder methods, not after.
`PortalPairSettings.withSourceTag(String)` attaches a label of your own, up to 256 characters.

## Entity splicing

```java
builder.entitySplicing(true);
```

With splicing on, an entity that overlaps an endpoint's opening is drawn in two parts. The part on its own side
renders normally. The part past the plane is cut away where it really is, and drawn coming out of the paired
endpoint instead, for anyone on that side and in views of it. Once the entity is fully through the plane it just
renders where it is. It's only a picture: the entity never moves to the other side.

A player in first person who pokes into a portal and looks through that same portal doesn't see their own
spliced body around the camera. Everyone else, and the player in third person, sees it.

Splicing is off by default and costs nothing while no pair or region has it on. Turning it on or off with
`update` doesn't restart the pair's views.

## Interaction

```java
builder.interaction(PortalInteraction.ENTITIES);
```

`PortalInteraction` says what a player can do to the far side through a pair's openings:

| Level | Through the window |
|---|---|
| `NONE` | nothing; the default |
| `ENTITIES` | attack entities and right-click them (trade, shear, ride, leash) |
| `FULL` | that, plus mining, placing, using blocks, and opening containers and other menus |

With `ENTITIES`, a block on the far side is out of reach: aiming at it acts as if the window weren't
interactive, so you hit whatever is behind you on your own side of the plane, usually air.

The server stays in charge. The client sends only the portal, its revision and what the player wants to do
(attack, use, start or stop mining). The server traces the ray again from the player's real eye position and
look direction and goes ahead only if it went through that one portal (no chains) at the pair's current
revision, ended within the player's block or entity reach measured along the whole bent ray, hit something the
pair's interaction level allows, is inside the world border, and passes `mayInteract` (spawn protection and
claims). Mining rechecks this every tick, and a container opened through a window closes when the ray to it
stops being valid. While the action runs, vanilla code that asks where the player is gets their pose carried
through the portal, so block facing, item use and menus behave as if the player stood on the far side.

Interaction follows the pair's sides and directionality: you can only act through an opening you can look
through. Like splicing, changing it with `update` doesn't restart the views, and it costs nothing while every
pair and region has it set to `NONE`.

## What clients do

A client only streams and draws a pair when the player is within `portalRenderDistanceBlocks` of it (64 by
default, in the client config). Cross-dimension views ask the server for the chunks, entities, light and
weather they need; the server streams them only while the client keeps asking, and stops a few seconds after the
view goes out of sight. None of this needs anything from you.

Endpoints that are far apart in the same dimension stream the same way. Endpoints near each other in the same
dimension reuse the chunks the player already has.
