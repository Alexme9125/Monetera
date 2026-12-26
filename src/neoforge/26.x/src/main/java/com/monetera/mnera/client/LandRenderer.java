package com.monetera.mnera.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.monetera.mnera.village.Projection;

import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

/** Depth-tested, translucent site edges. Positions are camera-relative before float conversion. */
final class LandRenderer {
    private LandRenderer() {}

    static void draw(SubmitCustomGeometryEvent event) {
        var lines = Projection.lines();
        if (lines.isEmpty()) return;
        var camera = event.getLevelRenderState().cameraRenderState.pos;
        event.getSubmitNodeCollector()
                .submitCustomGeometry(
                        event.getPoseStack(),
                        RenderTypes.lines(),
                        (pose, buffer) -> {
                            for (var stroke : lines) emit(stroke, camera, pose, buffer);
                        });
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
            out.addVertex(pose, x, y, z)
                    .setColor(line.argb())
                    .setNormal(pose, nx, ny, nz)
                    .setLineWidth(2.25F);
        }
    }
}
