package com.skyeshade.skyesight.api;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Immutable binary grid. Rows run top to bottom; columns run source-local left to right.
 * '#' is open, '.' is closed. Adjacent open cells have no internal collision boundary.
 */
public record PortalAperture(List<String> rows) {
    public static final PortalAperture RECTANGLE = new PortalAperture(List.of("#"));

    public PortalAperture {
        rows = List.copyOf(rows);
        if (rows.isEmpty() || rows.size() > 64 || rows.getFirst().isEmpty() || rows.getFirst().length() > 64)
            throw new IllegalArgumentException("Aperture must be a 1..64 by 1..64 grid");
        int width = rows.getFirst().length();
        if (rows.stream().anyMatch(r -> r.length() != width || !r.matches("[.#]+"))
                || rows.stream().noneMatch(r -> r.contains("#")))
            throw new IllegalArgumentException("Aperture requires equal rows of '#' and '.', with an open cell");
    }

    public static PortalAperture grid(String... rows) {
        return new PortalAperture(List.of(rows));
    }

    /**
     * Nonoverlapping open rectangles in normalized grid coordinates (top-left origin).
     */
    public record Rectangle(double left, double top, double right, double bottom) {
    }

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

    public boolean contains(PortalEndpoint endpoint, Vec3 local) {
        double u = local.x / endpoint.width() + .5, v = .5 - local.y / endpoint.height();
        return u >= 0 && u < 1 && v >= 0 && v < 1
                && rows.get((int) (v * rows.size())).charAt((int) (u * rows.getFirst().length())) == '#';
    }

}
