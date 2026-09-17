package com.skyeshade.skyesight.client.portal;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

public record PortalFrame(
        Vec3 position,
        Quaternionf rotation,
        float width,
        float height,
        boolean exactSeam
) {
    public PortalFrame(Vec3 position,Quaternionf rotation,float width,float height) {
        this(position,rotation,width,height,false);
    }
}
