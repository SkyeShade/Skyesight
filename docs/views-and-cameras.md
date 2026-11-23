# Views and cameras

Besides portals, Skyesight can render the world from any camera into a texture you sample yourself: a lens, a
security monitor, a map table, a scrying pool. The same streaming that feeds portals feeds these views, so a
camera can look at another dimension or somewhere far away.

Everything here runs on the client, on the render thread, and lives in `com.skyeshade.skyesight.api.client`.
Nothing is saved; recreate views when you need them.

## A camera view

```java
ResourceLocation id = ResourceLocation.fromNamespaceAndPath("mymod", "lens");

SkyesightCameraView view = SkyesightCameraApi.get(id).orElseGet(() -> SkyesightCameraApi.create(
        id, Level.NETHER, new Vec3(0, 80, 0), new Quaternionf(), 512, 512));
```

That's a 512 by 512 view with a 70 degree vertical field of view, 8 chunks of terrain and everything drawn.
`create` closes and replaces an open view with the same id, which is why the snippet looks it up first. The
longer overload takes the field of view, the terrain distance and a `SkyesightViewRenderOptions`.

Each frame you want a fresh image, move the camera if needed, render, then sample the output:

```java
view.setCamera(position, rotation);
view.render(partialTick);
int texture = view.output().colorTextureId();   // -1 until the first render
```

Bind `texture` like any GL texture in your own rendering. Skyesight owns the target behind it and may recreate it
after a resize, so call `output()` each frame instead of keeping the target or the id around. `output()` also
gives you the size, the depth texture and the raw `RenderTarget` if you need to interoperate with Minecraft's
framebuffer code; don't destroy or resize that target yourself.

When you're done:

```java
SkyesightCameraApi.destroy(id);
```

All views close when the player leaves the world.

## Changing a view

`camera()` gives you the pose: position, yaw, pitch and roll, or a quaternion, plus `copyFromMainCamera()` for
following the player. On the view itself, `resize`, `setFov`, `setRenderDistance`, `setDimension` and
`setRenderOptions` take effect on the next render. `setRemoteLoadRadiusLimit` caps how far around the camera the
server streams chunks for it, which is worth setting for small views.

## What gets streamed

A view into another dimension asks the server for the chunks, entities, light and weather around its camera,
the same way a portal does, and the server streams them while the view keeps rendering.

A view in the player's own dimension draws the chunks the player already has. If the camera can be far from the
player, ask for a watch region so the server streams around the camera too:

```java
SkyesightViewRenderOptions options = SkyesightViewRenderOptions.defaults().withWatchRegion(true);
```

When the thing that opened the view goes away on the server side (an item is put away, an ability ends), call
`SkyesightServerCameraApi.close(player, id)` on the server thread. That drops the server's streaming for that
player straight away instead of waiting for it to time out. It doesn't close the client view.

## Clip planes and custom projections

`SkyesightApi.get()` is the lower-level entry point. It takes a full `SkyesightViewSpec` and hands back a
`SkyesightViewHandle`, which is a camera view with two extra controls:

```java
SkyesightViewHandle handle = SkyesightApi.get().createView(new SkyesightViewSpec(
        id, Level.OVERWORLD, position, rotation, 8, 512, 512, 70f,
        SkyesightRenderMode.WORLD, SkyesightViewRenderOptions.defaults()));

handle.setClipPlane(new SkyesightClipPlane(exitCenter, exitNormal));
handle.setProjectionOverride(myProjection);
```

The clip plane becomes the near plane of the projection, so only what's on its positive side gets drawn; it's
how a portal-style view hides everything between the camera and the exit. The projection override replaces the
one built from the field of view and size. Clear both with `clearClipPlane()` and `clearProjectionOverride()`.

`SkyesightCameraApi` and `SkyesightApi` share the same views, so a view made through one can be looked up through
the other.

## Frozen entity visuals

`SkyesightEntitySliceApi.capture(entity, partialTick)` takes a frozen copy of how an entity looks right now. The
copy holds no live entity or level, so it can outlast the entity, and you can draw it cut by a plane, whole or in
two halves that move apart.

```java
try (FrozenEntityVisual visual = SkyesightEntitySliceApi.capture(entity, partialTick)) {
    SkyesightClipPlane plane = new SkyesightClipPlane(visual.position().add(0, 1, 0), new Vec3(0, 1, 0));
    visual.render(poseStack, buffers, light, cameraPosition, plane, ClipSide.NEGATIVE);   // the lower half
}
```

Draw inside a world render pass: `poseStack` is that pass's camera-relative pose, `cameraPosition` its camera.
The plane is in the coordinates of the capture. Other overloads take a root transform that moves the result,
and a `SliceRenderOptions` that caps the cut face with a texture (`SliceRenderOptions.ENERGY_CAP` uses the one
Skyesight ships). `renderHalves` draws both sides of one cut with separate transforms. You own the buffers, so
flush them as usual, and close the visual when you no longer need it.
