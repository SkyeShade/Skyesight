package com.skyeshade.skyesight.api;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** The pose of a camera view. Angles are in degrees, Minecraft conventions. Render thread only. */
public interface SkyesightViewCamera {
    /** Where the camera is. */
    Vec3 position();

    /** Pitch in degrees. */
    float pitch();

    /** Yaw in degrees. */
    float yaw();

    /** Roll in degrees. */
    float roll();

    /** The full rotation. */
    Quaternionf rotation();

    /** Moves the camera. */
    void setPosition(Vec3 position);

    /** Turns the camera, no roll. */
    void setRotation(float yaw, float pitch);

    /** Turns the camera. */
    void setRotation(float yaw, float pitch, float roll);
    /** Turns the camera. */
    void setRotation(Quaternionf rotation);
    /** Copies the player's camera pose. */
    void copyFromMainCamera();

    /** Copies the player's camera pose, moved by {@code offset}. */
    void copyFromMainCameraWithOffset(Vec3 offset);

}