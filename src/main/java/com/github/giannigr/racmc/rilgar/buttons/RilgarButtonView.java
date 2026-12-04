package com.github.giannigr.racmc.rilgar.buttons;

import com.github.giannigr.racmc.asset.level.RilgarButtonGeometry.ObjectPose;
import com.github.giannigr.racmc.collision.MovingTriangleViews.Identity;
import com.github.giannigr.racmc.collision.MovingTriangleViews.Surface;
import com.github.giannigr.racmc.rilgar.buttons.RilgarFloorButtons.Binding;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;

/** Bridges a whole accepted pair to the existing shared movement and presentation views. */
public record RilgarButtonView(Binding binding, long revision, List<Surface> surfaces) {
    public RilgarButtonView {
        surfaces = List.copyOf(surfaces);
    }

    public static RilgarButtonView of(Binding binding, long generation, long revision, List<AABB> reserved) {
        var surfaces = new ArrayList<Surface>(3);
        var parts = binding.parts();
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            var surface = part.surface();
            surfaces.add(new Surface(new Identity(part.row(), generation, revision),
                    binding.installed() ? surface.bounds() : reserved.get(i),
                    binding.installed() ? surface.mesh() : null));
        }
        return new RilgarButtonView(binding, revision, surfaces);
    }

    public static List<AABB> reservations(Binding binding) {
        return List.of(binding.plate().bounds(), turningBounds(binding.pair().mirrored(), binding.leaves().mirrored()),
                turningBounds(binding.pair().plain(), binding.leaves().plain()));
    }

    private static AABB turningBounds(ObjectPose object,
            com.github.giannigr.racmc.asset.level.RilgarButtonGeometry.Surface part) {
        var pivot = object.worldPivot();
        double radius = part.hull().points().stream().mapToDouble(point ->
                Math.hypot(point.x - pivot.x, point.z - pivot.z)).max().orElseThrow();
        return new AABB(pivot.x - radius, part.bounds().minY, pivot.z - radius,
                pivot.x + radius, part.bounds().maxY, pivot.z + radius);
    }
}
