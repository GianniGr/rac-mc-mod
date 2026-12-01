package com.github.giannigr.racmc.client.clank;

import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.asset.clank.Rac1ClankAssets.Role;
import com.github.giannigr.racmc.clank.Rac1ClankCapability.Action;
import com.github.giannigr.racmc.clank.Rac1ClankEquipment.Module;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.ship.Rac1TravelShip;
import com.github.giannigr.racmc.ship.ShipCockpitRefit;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Arrays;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import org.joml.Vector3f;
import java.util.List;
import com.github.giannigr.racmc.effect.EffectSignal.Point;

/** Regular textured mesh foundation. Native Steve/armor/cape remain; no root/pose hook. */
public final class Rac1ClankLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private record SeatedMesh(Rac1AnimatedAsset asset, float[] positions, float[] normals,
                              float centerX, float bottomY, float centerZ) {}
    private static Rac1AnimatedAsset checkedSeatAsset;
    private static SeatedMesh seated;

    public Rac1ClankLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }
    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
            float limbSwing, float limbAmount, float partial, float age, float yaw, float pitch) {
        var view = Rac1ClankClient.VIEWS.get(player.getUUID());
        if (view == null || !view.equipment().worn() || player.isInvisible()) {
            Rac1ClankAfterimages.forget(player.getUUID());return;
        }
        if (player.getVehicle() instanceof Rac1TravelShip ship && seatOccupied(ship, player)
                && seatedModel() != null) {
            Rac1ClankAfterimages.forget(player.getUUID());
            return; // The hull draws this same 601 instead of the carried pack.
        }
        Rac1ClankAfterimages.draw(pose,buffers,light,player,getParentModel(),view,partial);
        Rac1ClankAvClient.captureFeet(player.getUUID(),List.of(
                foot(pose,getParentModel().leftLeg),foot(pose,getParentModel().rightLeg)));
        pose.pushPose();
        try {
            Rac1ClankSteveMount.attach(pose,getParentModel().body); // exactly once after established root
            if(Rac1HydroLayer.draw(player.getUUID(),view,pose,buffers,light,partial))return;
            double serverTime = Rac1ClankClient.VIEWS.serverTime(player.getUUID(),
                    player.level().getGameTime() + partial);
            draw(Role.CLANK, pose, buffers, light, player.getUUID(),view,serverTime);
            if (view.equipment().selected() == Module.HELI)
                draw(Role.HELI, pose, buffers, light,player.getUUID(),view,serverTime);
            else if (view.equipment().selected() == Module.THRUSTER)
                draw(Role.THRUSTER, pose, buffers, light,player.getUUID(),view,serverTime);
        } finally {
            pose.popPose();
        }
    }

    private static boolean seatOccupied(Rac1TravelShip ship, AbstractClientPlayer wearer) {
        return ship.hasRefitCockpit() && ship.accessPhase() == Rac1TravelShip.AccessPhase.PILOTING
                && ship.getFirstPassenger() == wearer && wearer.getVehicle() == ship
                && !ship.isRemoved() && wearer.isAlive() && !wearer.isSpectator() && !wearer.isInvisible();
    }

    /** Visual-only companion seat. Neither ownership nor the ship's passenger list is touched. */
    public static void drawSeatedCompanion(Rac1TravelShip ship, PoseStack pose, MultiBufferSource buffers, int light) {
        if (!(ship.getFirstPassenger() instanceof AbstractClientPlayer wearer) || !seatOccupied(ship, wearer)) return;
        var view = Rac1ClankClient.VIEWS.get(wearer.getUUID());
        if (view == null || !view.equipment().worn()) return;
        var model = seatedModel();
        if (model == null) return;
        var origin = ShipCockpitRefit.CLANK_SEAT;
        pose.pushPose();
        try {
            pose.translate(origin.x, origin.y, origin.z);
            pose.mulPose(Axis.YP.rotationDegrees(-90)); // Imported +X forward becomes ship-local +Z.
            pose.translate(-model.centerX(), -model.bottomY(), -model.centerZ());
            Rac1MeshRenderer.render(pose, buffers, model.asset().mesh(), model.positions(), model.normals(),
                    Rac1ClankResources.textures(Role.CLANK), light, false);
        } finally {
            pose.popPose();
        }
    }

    private static SeatedMesh seatedModel() {
        var asset = Rac1ClankResources.model(Role.CLANK);
        if (asset == checkedSeatAsset) return seated;
        checkedSeatAsset = asset;
        seated = null;
        if (asset == null) return null;
        var clip = Arrays.stream(asset.animations()).filter(a -> a.name().equals("sequence_1"))
                .findFirst().orElse(null);
        if (clip == null || asset.mesh().positions().length == 0) return null;
        var palette = Rac1AnimationEvaluator.evaluate(asset.skeleton(), clip, 0, 1);
        float[] positions = new float[asset.mesh().positions().length], normals = new float[positions.length];
        Rac1AnimationEvaluator.pose(asset.mesh(), palette, positions, normals);
        var min = new Vector3f(Float.POSITIVE_INFINITY);
        var max = new Vector3f(Float.NEGATIVE_INFINITY);
        for (int at = 0; at < positions.length; at += 3) {
            var point = new Vector3f(positions[at], positions[at + 1], positions[at + 2]);
            if (!point.isFinite()) return null;
            min.min(point); max.max(point);
        }
        var bay = ShipCockpitRefit.CLANK_BAY;
        if (max.z - min.z > bay.getXsize() || max.y - min.y > bay.getYsize()
                || max.x - min.x > bay.getZsize()) return null;
        seated = new SeatedMesh(asset, positions, normals, (min.x + max.x) / 2, min.y, (min.z + max.z) / 2);
        return seated;
    }
    private static Point foot(PoseStack pose,net.minecraft.client.model.geom.ModelPart leg) {
        pose.pushPose();
        try {
            leg.translateAndRotate(pose);
            var at=pose.last().pose().transformPosition(new Vector3f(0,.75f,0));
            var camera=net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            return new Point(camera.x+at.x,camera.y+at.y,camera.z+at.z);
        } finally {pose.popPose();}
    }
    private static void draw(Role role, PoseStack pose, MultiBufferSource buffers, int light,
            java.util.UUID player,com.github.giannigr.racmc.clank.Rac1ClankSession.Snapshot view,
            double serverTime) {
        var model = Rac1ClankResources.model(role);
        if (model == null) return;
        float[] matrices=Rac1ClankPlayback.pose(player,role,model,view,serverTime);
        if(role==Role.THRUSTER)Rac1ClankAvClient.capture(player,model,
                Rac1ClankPlayback.chain(player,role,model),pose.last().pose());
        float[] positions = new float[model.mesh().positions().length];
        float[] normals = new float[positions.length];
        Rac1AnimationEvaluator.pose(model.mesh(), matrices, positions, normals);
        Rac1MeshRenderer.render(pose, buffers, model.mesh(), positions, normals,
                Rac1ClankResources.textures(role), light, false);
    }
}
