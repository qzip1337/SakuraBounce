/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.injection.mixins.minecraft.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.ccbluex.liquidbounce.features.module.modules.acault.itemspin.ModuleItemSpin;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Supplier;

/**
 * Spins a single item layer around its own centre.
 *
 * Only the rotation is touched - translation and scale of the vanilla pose are preserved, so the
 * item keeps its size and position. The rotation itself is expressed in camera space (so the Y
 * axis is the real vertical one) and converted back into item model space, which makes the item
 * turn like on a turntable instead of tumbling along its own tilted axis.
 */
@Mixin(ItemStackRenderState.LayerRenderState.class)
public abstract class MixinItemSpinLayer {

    @Shadow
    private Supplier<Vector3fc[]> extents;

    @Unique
    private final Matrix4f liquid_bounce$displayPose = new Matrix4f();

    @Inject(
        method = "submit",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState;applyTransform(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;)V",
            shift = At.Shift.BEFORE
        )
    )
    private void hookCaptureDisplayPose(
        PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, int overlayCoords,
        int outlineColor, CallbackInfo ci
    ) {
        liquid_bounce$displayPose.set(poseStack.last().pose());
    }

    @Inject(
        method = "submit",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState;applyTransform(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;)V",
            shift = At.Shift.AFTER
        )
    )
    private void hookItemSpinLayer(
        PoseStack poseStack, SubmitNodeCollector submitNodeCollector, int lightCoords, int overlayCoords,
        int outlineColor, CallbackInfo ci
    ) {
        if (!ModuleItemSpin.shouldSpin()) {
            return;
        }

        Vector3f center = liquid_bounce$modelCenter();
        if (center == null) {
            return;
        }

        Matrix4f pose = poseStack.last().pose();

        // Rotation part of the display transform (model space -> camera space). Built from the two
        // normalized matrices instead of inverting, because the display transform carries a
        // non-uniform scale that makes its inverse numerically noisy and the spin stutter.
        Matrix3f beforeRotation = liquid_bounce$normalizedRotation(liquid_bounce$displayPose);
        Matrix3f afterRotation = liquid_bounce$normalizedRotation(pose);
        Matrix3f displayRotation = liquid_bounce$orthonormalize(
            new Matrix3f(beforeRotation).transpose().mul(afterRotation, new Matrix3f())
        );

        // Rotation written in camera space: tilt around the horizontal axis, then spin around the chosen axis.
        Matrix3f cameraRotation = new Matrix3f()
            .rotationX((float) Math.toRadians(ModuleItemSpin.tiltDegrees()))
            .mul(liquid_bounce$axisRotation(ModuleItemSpin.rotationAxis(), ModuleItemSpin.angleDegrees()),
                new Matrix3f());

        // Convert the camera space rotation into model space, so rotateAround can be used.
        Matrix3f modelRotation = liquid_bounce$orthonormalize(
            new Matrix3f(displayRotation).transpose()
                .mul(cameraRotation, new Matrix3f())
                .mul(displayRotation, new Matrix3f())
        );

        poseStack.last().rotateAround(new Quaternionf().setFromNormalized(modelRotation), center.x, center.y, center.z);
    }

    @Unique
    private Vector3f liquid_bounce$modelCenter() {
        Vector3fc[] corners = extents.get();
        if (corners == null || corners.length == 0) {
            return null;
        }

        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;

        for (Vector3fc corner : corners) {
            minX = Math.min(minX, corner.x());
            minY = Math.min(minY, corner.y());
            minZ = Math.min(minZ, corner.z());
            maxX = Math.max(maxX, corner.x());
            maxY = Math.max(maxY, corner.y());
            maxZ = Math.max(maxZ, corner.z());
        }

        return new Vector3f((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f);
    }

    @Unique
    private static Matrix3f liquid_bounce$normalizedRotation(Matrix4f matrix) {
        Matrix3f linear = new Matrix3f(matrix);

        Vector3f columnX = linear.getColumn(0, new Vector3f());
        Vector3f columnY = linear.getColumn(1, new Vector3f());
        Vector3f columnZ = linear.getColumn(2, new Vector3f());

        if (columnX.lengthSquared() > 1.0E-8f) {
            columnX.normalize();
        }
        if (columnY.lengthSquared() > 1.0E-8f) {
            columnY.normalize();
        }
        if (columnZ.lengthSquared() > 1.0E-8f) {
            columnZ.normalize();
        }

        return new Matrix3f().set(columnX, columnY, columnZ);
    }

    /**
     * Gram-Schmidt orthonormalisation. Keeps the matrix a proper rotation so the quaternion built
     * from it stays stable frame to frame (JOML of this version has no {@code orthonormalize()}).
     */
    @Unique
    private static Matrix3f liquid_bounce$orthonormalize(Matrix3f matrix) {
        Vector3f axisX = matrix.getColumn(0, new Vector3f());
        Vector3f axisY = matrix.getColumn(1, new Vector3f());

        if (axisX.lengthSquared() <= 1.0E-8f) {
            return new Matrix3f();
        }

        axisX.normalize();
        axisY.fma(-axisX.dot(axisY), axisX);

        if (axisY.lengthSquared() <= 1.0E-8f) {
            return new Matrix3f();
        }

        axisY.normalize();

        Vector3f axisZ = new Vector3f(axisX).cross(axisY).normalize();

        return new Matrix3f().set(axisX, axisY, axisZ);
    }

    @Unique
    private static Matrix3f liquid_bounce$axisRotation(Axis axis, float degrees) {
        float radians = (float) Math.toRadians(degrees);

        if (axis == Axis.XP) {
            return new Matrix3f().rotationX(radians);
        }

        if (axis == Axis.ZP) {
            return new Matrix3f().rotationZ(radians);
        }

        return new Matrix3f().rotationY(radians);
    }

}
