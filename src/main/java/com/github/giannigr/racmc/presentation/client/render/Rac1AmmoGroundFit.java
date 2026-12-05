package com.github.giannigr.racmc.presentation.client.render;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.mojang.blaze3d.vertex.PoseStack;

/** Place the indexed support plane at the entity's feet, retaining the retail XZ origin. */
record Rac1AmmoGroundFit(float blocksPerUnit, float supportY) {
    static Rac1AmmoGroundFit of(Rac1Mesh mesh, float blocksPerUnit) {
        float bottom = Float.POSITIVE_INFINITY;
        var positions = mesh.positions();
        for (int vertex : mesh.indices()) {
            bottom = Math.min(bottom, positions[3 * vertex + 1]);
        }
        return new Rac1AmmoGroundFit(blocksPerUnit, Float.isFinite(bottom) ? bottom : 0f);
    }

    void apply(PoseStack pose, float multiplier) {
        float scale = blocksPerUnit * multiplier;
        pose.scale(scale, scale, scale);
        pose.translate(0, -supportY, 0);
    }
}
