package com.monetera.mnera.forge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.monetera.mnera.village.Projection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;

/** Depth-tested, translucent site edges. Positions are camera-relative before float conversion. */
final class LandRenderer {
    private LandRenderer() {}

    static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var lines = Projection.lines();
        if (lines.isEmpty()) return;
        var camera = event.getCamera().getPosition();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var buffer = buffers.getBuffer(RenderType.lines());
        for (var stroke : lines) emit(stroke, camera, event.getPoseStack().last(), buffer);
        buffers.endBatch(RenderType.lines());
    }

    private static void emit(
            Projection.Stroke line, Vec3 camera, PoseStack.Pose pose, VertexConsumer out) {
        var a = line.start();
        var b = line.end();
        int nx = Integer.signum(b.x() - a.x());
        int ny = Integer.signum(b.y() - a.y());
        int nz = Integer.signum(b.z() - a.z());
        for (int i = 0; i < 2; i++) {
            var p = i == 0 ? a : b;
            float x = (float) (p.x() - camera.x);
            float y = (float) (p.y() + 0.035 - camera.y);
            float z = (float) (p.z() - camera.z);
            out.vertex(pose.pose(), x, y, z)
                    .color(line.argb())
                    .normal(pose.normal(), nx, ny, nz)
                    .endVertex();
        }
    }
}
