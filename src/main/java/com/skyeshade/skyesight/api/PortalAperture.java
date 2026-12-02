package com.skyeshade.skyesight.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * The see-through shape of an endpoint, as a grid stretched over its rectangle. Rows run top to bottom
 * and columns left to right as seen from the front; {@code '#'} is open and {@code '.'} is closed. At most 64 by 64,
 * and at least one cell must be open.
 * <pre>{@code PortalAperture.grid(".###.", "#####", "#####", "#####", ".###.")}</pre>
 * gives a rounded opening.
 * <p>
 * An aperture can also follow a texture, see {@link #texture}. Every client loads that texture from its own
 * resources and stretches it over the rectangle, so a resource pack that reshapes the texture reshapes the opening
 * too. The grid is still what the server uses (for reaching through), and what a client uses if the texture is
 * missing.
 */
public record PortalAperture(List<String> rows, ResourceLocation texture) {
    /** The whole rectangle is open. The default. */
    public static final PortalAperture RECTANGLE = new PortalAperture(List.of("#"));

    /** A grid aperture with no texture. */
    public PortalAperture(List<String> rows) {
        this(rows, null);
    }

    public PortalAperture {
        rows = List.copyOf(rows);
        if (rows.isEmpty() || rows.size() > 64 || rows.getFirst().isEmpty() || rows.getFirst().length() > 64)
            throw new IllegalArgumentException("Aperture must be a 1..64 by 1..64 grid");
        int width = rows.getFirst().length();
        if (rows.stream().anyMatch(r -> r.length() != width || !r.matches("[.#]+"))
                || rows.stream().noneMatch(r -> r.contains("#")))
            throw new IllegalArgumentException("Aperture requires equal rows of '#' and '.', with an open cell");
    }

    /** Shorthand for the constructor. */
    public static PortalAperture grid(String... rows) {
        return new PortalAperture(List.of(rows));
    }

    /**
     * An opening shaped like a texture: pixels with any alpha are open, transparent ones are closed. The texture is
     * stretched over the endpoint as seen from the front, top row at the top. Give it like a model texture
     * ({@code mymod:block/portal_mask}, meaning {@code assets/mymod/textures/block/portal_mask.png}) or as a full
     * path. An animated texture (one with a {@code .mcmeta}) uses its first frame. The server treats it as the
     * whole rectangle.
     */
    public static PortalAperture texture(ResourceLocation texture) {
        return new PortalAperture(List.of("#"), java.util.Objects.requireNonNull(texture));
    }

    /** A copy that follows {@code texture} on clients and falls back to this grid elsewhere. */
    public PortalAperture withTexture(ResourceLocation texture) {
        return new PortalAperture(rows, texture);
    }

    /** One open rectangle, in 0..1 grid coordinates from the top left. */
    public record Rectangle(double left, double top, double right, double bottom) {
    }

    /** The open cells merged into as few non-overlapping rectangles as possible. */
    public List<Rectangle> rectangles() {
        int width = rows.getFirst().length(), height = rows.size();
        var result = new ArrayList<Rectangle>();
        var previous = new HashMap<Long, Integer>();
        for (int y = 0; y < height; y++) {
            var current = new HashMap<Long, Integer>();
            for (int x = 0; x < width; ) {
                if (rows.get(y).charAt(x) != '#') {
                    x++;
                    continue;
                }
                int start = x;
                while (x < width && rows.get(y).charAt(x) == '#') x++;
                long key = ((long) start << 32) | x;
                Integer index = previous.get(key);
                if (index == null) {
                    index = result.size();
                    result.add(new Rectangle((double) start / width, (double) y / height, (double) x / width, (double) (y + 1) / height));
                } else {
                    var r = result.get(index);
                    result.set(index, new Rectangle(r.left, r.top, r.right, (double) (y + 1) / height));
                }
                current.put(key, index);
            }
            previous = current;
        }
        return List.copyOf(result);
    }

    /** Whether a point in {@code endpoint}'s local coordinates (x right, y up) falls in an open cell. */
    public boolean contains(PortalEndpoint endpoint, Vec3 local) {
        double u = local.x / endpoint.width() + .5, v = .5 - local.y / endpoint.height();
        return u >= 0 && u < 1 && v >= 0 && v < 1
                && rows.get((int) (v * rows.size())).charAt((int) (u * rows.getFirst().length())) == '#';
    }

}
