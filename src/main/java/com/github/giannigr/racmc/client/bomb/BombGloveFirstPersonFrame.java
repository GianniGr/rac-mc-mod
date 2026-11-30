package com.github.giannigr.racmc.client.bomb;

import com.github.giannigr.racmc.client.WeaponFirstPersonFraming;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;

/** Camera-space carry layout, scaled by the active world projection, not the body rig. */
final class BombGloveFirstPersonFrame {
    private BombGloveFirstPersonFrame() {}

    record Lens(double x, double y, double shiftX, double shiftY) {
        static Lens of(Matrix4fc m) {
            if (!(m.m00() > 0) || !(m.m11() > 0) || !Float.isFinite(m.m00()) || !Float.isFinite(m.m11())
                    || !Float.isFinite(m.m20()) || !Float.isFinite(m.m21())) return new Lens(1, 1.43, 0, 0);
            return new Lens(m.m00(), m.m11(), m.m20(), m.m21());
        }

        Vec3 at(double ndcX, double ndcY, double depth) {
            return new Vec3((ndcX + shiftX) * depth / x, (ndcY + shiftY) * depth / y, -depth);
        }
    }

    record Frame(Vec3 palm, Quaternionf rotation) {}

    static Quaternionf heldBombRotation(Quaternionf armToCamera, Quaternionf cameraToWorld, double toRelease) {
        // Rest with the cap on the palmar side. Camera motion moves the whole
        // hand but cannot rotate the held mesh relative to this local frame.
        var seated = new Quaternionf(armToCamera).rotateX((float) (-Math.PI / 2));
        if (toRelease == 0) return seated;
        // Only the forward cast hands orientation over to the world flight basis.
        return seated.slerp(new Quaternionf(cameraToWorld).conjugate(), (float) (toRelease * toRelease));
    }

    static Frame sample(Lens lens, boolean right, Vec3 release, BombGloveStevePose.Motion motion) {
        int side = right ? 1 : -1;
        // Keep roughly the same apparent bomb and glove size at normal and wide FOV.
        double depth = WeaponFirstPersonFraming.carryDepth(lens.y, -.045 * motion.back() + .04 * motion.follow());
        double x = side * (WeaponFirstPersonFraming.SIDE + .11 * motion.back() - .11 * motion.follow());
        double y = WeaponFirstPersonFraming.HEIGHT - .035 * motion.back() + .15 * motion.follow();
        var composed = lens.at(x, y, depth);
        // Project an off-edge elbow, closer to the eye than the glove. The wrist
        // settles below it in camera units, while foreshortening makes the arm
        // enter diagonally from the low outside edge rather than from above.
        var elbow = lens.at(side * .93, -.71, depth * .52);
        // Converge only at the end of wind-up. The release is still the actual
        // outgoing world point, even if it is outside the view at steep pitch.
        double releasedY = release.z < -.05 ? lens.y * release.y / -release.z - lens.shiftY : 2;
        // An off-edge real socket cannot be reframed without moving the flight.
        // Hold the usable layout longer in that case, then join exactly once.
        // Fade the early join in over the inside edge of the lane. A look turn
        // crossing either edge during the cast must not jump the hand forward.
        double laneDepth = Math.min(releasedY + .62, -.12 - releasedY);
        double inside = Math.clamp(laneDepth / .10, 0, 1);
        double joinStart = .78 - .24 * inside * inside * (3 - 2 * inside);
        double t = Math.clamp((motion.toRelease() - joinStart) / (1 - joinStart), 0, 1);
        double join = t * t * (3 - 2 * t);
        var palm = join == 1 ? release : composed.lerp(release, join);
        // Pitch the arm across the view as it reaches the closer world socket:
        // pointing the long casing toward the lens there could cross the eye plane.
        double reach = Math.clamp((1.04 + palm.z) / .34, 0, 1);
        double turn = reach * reach * (3 - 2 * reach);
        var line = composed.subtract(elbow).normalize().lerp(new Vec3(-.88 * side, .44, -.025).normalize(), turn);
        // The worn shell uses the vanilla arm's transverse axis. Viewed from the
        // player's side of the wrist it points to camera-left, not camera-right.
        var roll = BombGloveStevePose.frame(line, new Vec3(-1, 0, 0));
        // Only a small wrist turn around the arm; no camera-pitch or body-yaw-driven barrel roll.
        roll.rotateY((float) (side * (.21 * motion.back() + .08 * motion.toRelease() - .14 * motion.follow())));
        return new Frame(palm, roll);
    }
}
