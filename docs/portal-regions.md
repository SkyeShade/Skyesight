# Portal regions

A region is a big flat opening: a stretch of floor, sky or wall that shows another place across its whole
area. Think of an Overworld valley floor that looks down into the Nether, or a ceiling that shows the sky of
another dimension. Pairs top out at 64 by 64 blocks; a region can be thousands of blocks long, because each
client only draws a window of it around the viewer.

Like pairs, regions are windows only. Nothing crosses, and the plane doesn't block movement.

## Registering

```java
SkyesightPortalRegionApi.register(server, definition);   // add or replace
SkyesightPortalRegionApi.get(server, id);                // the current definition, or null
SkyesightPortalRegionApi.remove(server, id);             // gone from every client
```

Server thread only. Regions last for the server session, so register yours again on every start; an unchanged
definition is a no-op. Registering loads no chunks. Each client streams what its own window needs, only while
it's near the plane.

## The definition

```java
new PortalRegionDefinition(
        ResourceLocation id,
        PortalRegionFrame source,          // where the plane is, in the viewer's dimension
        PortalRegionFrame destination,     // where it maps to
        PortalRegionShape shape,           // which parts of the plane are open
        PortalSidedness sidedness,         // which side of the plane you see it from
        boolean bidirectional,             // also open the view back from the destination
        double activationDistance,         // blocks from the plane before anything streams
        int renderRadiusChunks,            // terrain drawn around the window
        int entityRadiusChunks,            // entities drawn, at most the terrain radius
        int simulationRadiusChunks,        // far side kept ticking on the server, at most the entity radius
        PortalRegionWindowSettings windowSettings,
        boolean entitySplicing,
        PortalInteraction interaction)
```

Shorter constructors drop the last arguments from the end: no interaction, then no splicing, then default
window settings, then no simulation. The record is immutable; `withWindowSettings(...)`,
`withEntitySplicing(...)` and `withInteraction(...)` give changed copies.

The constructor checks its radii and throws `IllegalArgumentException` if they don't fit: terrain radius 1 to
128, entity radius at most that, simulation radius at most the entity radius, and the terrain radius has to
contain the window plus its warm margin. `windowSettings.minimumChunkRadius()` tells you the smallest terrain
radius a given window needs.

## Frames

A `PortalRegionFrame` is a dimension, an origin and a rotation. In frame coordinates, X and Y are the region's
U and V axes along the plane, and Z is the normal.

```java
var flat = new Quaternionf().rotateX((float) Math.PI / 2);   // U = east, V = south, normal = down
var source = new PortalRegionFrame(Level.OVERWORLD, new Vec3(0, 60, 0), flat);
var destination = new PortalRegionFrame(Level.NETHER, new Vec3(0, 100, 0),
        new Quaternionf(flat).rotateY((float) Math.PI));
```

Give the destination frame the source rotation turned half a turn about Y, as above, and the mapping is a plain
offset: east stays east, up stays up, and a point at the source origin shows the destination origin. If both
frames use the same rotation, the far side comes out turned around. Any rigid rotation works, it's just harder
to reason about.

`frame.local(point)` and `frame.world(u, v, n)` convert between world and frame coordinates, and
`definition.mapPosition(point)` tells you where a source point appears on the destination side.

## Shapes

A `PortalRegionShape` is a union of strips: axis-aligned rectangles in whole-block U/V coordinates, minimum
inclusive and maximum exclusive.

```java
PortalRegionShape.rectangle(-1000, -24, 1000, 24);    // a 2000 by 48 strip

new PortalRegionShape(List.of(                         // two openings with a gap between
        new PortalRegionShape.Strip(0, -8, 16, 8),
        new PortalRegionShape.Strip(32, -8, 48, 8)));
```

Strips can overlap, touch or stand apart, which is how you get holes and odd outlines. A shape holds up to 4096
strips. Lookups go through an index, so long shapes with many strips stay cheap.

## Sides

The front of the plane is the side the normal points to. With the flat frame above the normal points down, so
the front is underneath: `BACK_ONLY` means the region is seen from above, looking down, and `FRONT_ONLY` from
below. `BOTH` works from either side.

With `bidirectional` true, players in the destination dimension also get a window back into the source. That
reverse window obeys the same sidedness, measured against the destination frame.

## Windows

A client draws a square window of the region, centred under the camera and clipped to the shape, and keeps a
bigger warm area of terrain streamed around it so moving doesn't expose holes. `PortalRegionWindowSettings`
sets the sizes, in blocks:

```java
new PortalRegionWindowSettings(
        128,   // visibleSize: the drawn square
        32,    // warmMargin: extra terrain kept loaded on each side
        16,    // lookAhead: how far the warm area shifts the way you're moving
        8)     // hysteresis: how far you move before the warm area re-centres
```

Those are the defaults. The visible square follows the camera smoothly; the warm area moves in 16-block steps.
The edge of the window is a hard cutoff with the destination's fog, so at grazing angles you can see where it
ends. A bigger window shows more and costs more terrain.

A window only exists while the viewer is within `activationDistance` of the plane and over an open part of the
shape (seen from the right side). Walk away and the window and its streaming stop.

## Radii and cost

Terrain radius is the main cost. Entities are drawn within the entity radius. A simulation radius above zero
keeps that many chunks of the far side ticking on the server while someone looks through, so mobs move and crops
grow. With 0 the region ticks nothing on its own, and the far side only moves where something else keeps it
loaded and ticking. That's fine for most scenery.

## Splicing

`entitySplicing` works as on pairs: an entity overlapping an open part of the plane shows its far half coming
out of the destination. On regions the entity's eye decides which side it belongs to, so a player standing on
a floor region counts as above it.

## Interaction

`interaction` works as on pairs: `NONE` by default, `ENTITIES` to attack and right-click entities through the
open parts of the plane, `FULL` to mine, place, use blocks and open containers as well. The server checks every
action the same way, against the region's revision. On a bidirectional region it applies both ways.

## Trying it in game

`/skyesightregion horizontal <length> <destination> <destinationY>` registers a test region four blocks under
you, `length` by 48 blocks along X, using the frames above. Look down at it. `/skyesightregion configure
<visibleSize> <warmMargin>` changes its window, `/skyesightregion splicing <true|false>` its splicing,
`/skyesightregion interaction <none|entities|full>` what you can do through it, and
`/skyesightregionstatus` shows what your client is drawing.
