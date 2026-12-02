package com.github.giannigr.racmc.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gold.weapon.Rac1GoldWeaponNetwork;
import com.github.giannigr.racmc.gold.weapon.Rac1GoldWeaponNetwork.Hands;
import com.github.giannigr.racmc.gold.weapon.Rac1GoldWeaponNetwork.Self;
import java.util.IdentityHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Client view of local entitlement or a tracked player's currently displayed hands. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldWeaponClient {
    private static final Map<RemotePlayer, Hands> TRACKED = new IdentityHashMap<>();
    private static LocalPlayer owner;
    private static Self self;

    private Rac1GoldWeaponClient() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> Rac1GoldWeaponNetwork.install(Rac1GoldWeaponClient::receiveSelf,
                Rac1GoldWeaponClient::receiveHands));
    }

    /** For presentation of the local player's own inventory (e.g. hotbar or GUI). */
    public static boolean isGold(Player player, ItemStack stack) {
        if (player == null || player != owner || player != Minecraft.getInstance().player || self == null) return false;
        var family = family(stack);
        return family != null && self.owns(family);
    }

    /** For a specific hand of the local player or a currently tracked remote player. */
    public static boolean isGold(Player player, InteractionHand hand, ItemStack stack) {
        var mc = Minecraft.getInstance();
        if (player == null || player.level() != mc.level || !player.isAlive() || player.isSpectator()
                || !ItemStack.isSameItem(player.getItemInHand(hand), stack)) return false;
        if (player == mc.player) return isGold(player, stack);
        var hands = TRACKED.get(player);
        if (hands == null) return false;
        var shown = hand == InteractionHand.MAIN_HAND ? hands.mainHand() : hands.offHand();
        return shown != null && family(stack) == shown;
    }

    private static void receiveSelf(Self packet, IPayloadContext context) {
        var player = current(context);
        if (player == null) return;
        owner = player;
        self = packet;
    }

    private static void receiveHands(Hands packet, IPayloadContext context) {
        var local = current(context);
        if (local == null || !local.level().dimension().location().equals(packet.dimension())
                || !(local.level().getEntity(packet.entityId()) instanceof RemotePlayer remote)
                || !remote.getUUID().equals(packet.actor())) return;
        if (packet.mainHand() == null && packet.offHand() == null) TRACKED.remove(remote);
        else TRACKED.put(remote, packet);
    }

    @Nullable
    private static LocalPlayer current(IPayloadContext context) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player != context.player() || player.level() != mc.level
                || player.connection.getConnection() != context.connection()
                || !context.connection().isConnected()) return null;
        return player;
    }

    @Nullable
    private static Rac1GoldWeapon family(ItemStack stack) {
        return stack.isEmpty() ? null : Rac1GoldWeapon.byBaseItemId(
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()).orElse(null);
    }

    @SubscribeEvent
    public static void left(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof RemotePlayer remote) TRACKED.remove(remote);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        owner = null;
        self = null;
        TRACKED.clear();
    }
}
