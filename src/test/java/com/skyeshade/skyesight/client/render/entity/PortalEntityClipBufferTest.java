package com.skyeshade.skyesight.client.render.entity;

import com.skyeshade.skyesight.client.render.slice.EntityClipBuffer;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PortalEntityClipBufferTest {
    @Test
    void sourceKeepsFeatureGeometryOutsideApertureWithoutOverlappingPieces() {
        var quad = List.of(new float[]{-2,-1,0},new float[]{2,-1,0},new float[]{2,1,0},new float[]{-2,1,0});
        var aperture = List.of(new Vector4f(1,0,0,1),new Vector4f(-1,0,0,1));
        var remainder = EntityClipBuffer.subtract(quad, aperture);
        assertEquals(2, remainder.size());
        double area = remainder.stream().mapToDouble(PortalEntityClipBufferTest::area).sum();
        assertEquals(4,area,1e-6);
        assertTrue(remainder.stream().flatMap(List::stream).allMatch(v -> Math.abs(v[0]) >= 1));
    }

    private static double area(List<float[]> polygon) {
        double sum = 0;
        for(int i=0;i<polygon.size();i++) {
            var a=polygon.get(i); var b=polygon.get((i+1)%polygon.size());
            sum += a[0]*b[1]-b[0]*a[1];
        }
        return Math.abs(sum)/2;
    }

    @Test
    void cutsQuadAndInterpolatesTextureCoordinates() {
        var quad = List.of(new float[]{-1, -1, 0, 0}, new float[]{1, -1, 0, 1}, new float[]{1, 1, 0, 1}, new float[]{-1, 1, 0, 0});
        var clipped = EntityClipBuffer.clip(quad, new Vector4f(1, 0, 0, 0));
        assertEquals(4, clipped.size());
        assertTrue(clipped.stream().allMatch(v -> v[0] >= 0));
        assertEquals(2, clipped.stream().filter(v -> v[0] == 0 && v[3] == .5f).count());
        assertTrue(EntityClipBuffer.clip(quad, new Vector4f(1, 0, 0, -2)).isEmpty());
    }
}
