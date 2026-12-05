package com.github.giannigr.racmc.gameplay.mechanism;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A rigid placement driven solely by an accepted normalized progress value. */
public record MechanismTrack(Pose rest, Vec3 translation, double localXRotation, List<AABB> localPieces) {
    // At most 126 segments even for a whole half-turn; normal tick deltas need far fewer.
    private static final double SWEEP_ANGLE = .025;

    public MechanismTrack {
        if (!finite(translation) || !Double.isFinite(localXRotation) || Math.abs(localXRotation) > Math.PI) {
            throw new IllegalArgumentException("Invalid mechanism motion");
        }
        localPieces = List.copyOf(localPieces);
        if (localPieces.isEmpty()) {
            throw new IllegalArgumentException("Mechanism has no occupied pieces");
        }
        for (AABB piece : localPieces) {
            if (!finite(piece.getMinPosition()) || !finite(piece.getMaxPosition())
                    || piece.getXsize() <= 0 || piece.getYsize() <= 0 || piece.getZsize() <= 0) {
                throw new IllegalArgumentException("Invalid mechanism piece");
            }
        }
    }

    /** Local coordinates use the supplied basis and uniform scale, with origin at the placement pivot. */
    public record Pose(Vec3 pivot, Vec3 axisX, Vec3 axisY, Vec3 axisZ, double scale) {
        public Pose {
            if (!finite(pivot) || !unit(axisX) || !unit(axisY) || !unit(axisZ)
                    || axisX.cross(axisY).distanceToSqr(axisZ) > 1e-12 || !Double.isFinite(scale) || scale <= 0) {
                throw new IllegalArgumentException("Invalid mechanism placement basis");
            }
        }

        public Vec3 transform(Vec3 localPoint) {
            return pivot.add(axisX.scale(localPoint.x * scale))
                    .add(axisY.scale(localPoint.y * scale)).add(axisZ.scale(localPoint.z * scale));
        }

        private MechanismBox box(AABB local, double rotationPadding) {
            Vec3 half = new Vec3(local.getXsize(), local.getYsize(), local.getZsize()).scale(scale * .5);
            return new MechanismBox(transform(local.getCenter()), axisX, axisY, axisZ,
                    half.add(0, rotationPadding, rotationPadding));
        }
    }

    public Pose sample(double progress) {
        if (!validProgress(progress)) {
            throw new IllegalArgumentException("Invalid mechanism progress");
        }
        double angle = localXRotation * progress;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        return new Pose(rest.pivot.add(translation.scale(progress)), rest.axisX,
                rest.axisY.scale(cos).add(rest.axisZ.scale(sin)),
                rest.axisZ.scale(cos).subtract(rest.axisY.scale(sin)), rest.scale);
    }

    public List<MechanismBox> pieces(double progress) {
        Pose pose = sample(progress);
        return localPieces.stream().map(piece -> pose.box(piece, 0)).toList();
    }

    /** Exact continuous translation, with a conservative bounded enclosure of intervening rotation. */
    public List<SweptPiece> sweep(double previous, double proposed) {
        if (!validProgress(previous) || !validProgress(proposed)) {
            throw new IllegalArgumentException("Invalid mechanism progress");
        }
        double delta = proposed - previous;
        int segments = Math.max(1, (int) Math.ceil(Math.abs(delta * localXRotation) / SWEEP_ANGLE));
        double step = delta / segments;
        Vec3 shift = translation.scale(step);
        double paddingFactor = 2 * rest.scale * Math.sin(Math.abs(step * localXRotation) / 4);
        var pieces = new ArrayList<SweptPiece>(segments * localPieces.size());
        for (int i = 0; i < segments; i++) {
            Pose middle = sample(previous + (i + .5) * step);
            Pose start = new Pose(middle.pivot.subtract(shift.scale(.5)), middle.axisX,
                    middle.axisY, middle.axisZ, middle.scale);
            for (AABB piece : localPieces) {
                // In the mid-angle basis, a corner cannot deviate farther than this
                // chord in either radial direction. The axial extent is unchanged.
                double y = Math.max(Math.abs(piece.minY), Math.abs(piece.maxY));
                double z = Math.max(Math.abs(piece.minZ), Math.abs(piece.maxZ));
                pieces.add(new SweptPiece(start.box(piece, paddingFactor * Math.hypot(y, z)), shift));
            }
        }
        return List.copyOf(pieces);
    }

    public record SweptPiece(MechanismBox start, Vec3 shift) {
        public AABB bounds() {
            return start.bounds().expandTowards(shift);
        }

        public boolean intersects(AABB obstruction) {
            return start.sweep(obstruction, shift.reverse()) < 1;
        }
    }

    public static boolean validProgress(double progress) {
        return progress >= 0 && progress <= 1;
    }

    private static boolean unit(Vec3 direction) {
        return Math.abs(direction.lengthSqr() - 1) <= 1e-12;
    }

    private static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
