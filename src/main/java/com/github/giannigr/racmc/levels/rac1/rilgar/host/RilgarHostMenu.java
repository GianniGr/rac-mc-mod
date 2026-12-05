package com.github.giannigr.racmc.levels.rac1.rilgar.host;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.race.RilgarRaceLobby;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/** Vanilla container lifetime with a private, single-use token even when vanilla menu IDs wrap. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class RilgarHostMenu extends AbstractContainerMenu {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(
            RacMcConstants.MOD_ID, "rilgar_race_modes");
    public static final DeferredHolder<MenuType<?>, MenuType<RilgarHostMenu>> TYPE =
            DeferredHolder.create(Registries.MENU, ID);
    private static final int TIMEOUT = 20 * 60;
    private record Audience(ServerPlayer player, ServerGamePacketListenerImpl connection,
                            RilgarRaceHost host, int openedAt) {}

    private final UUID token;
    private final @Nullable Audience audience;
    private boolean consumed;

    private RilgarHostMenu(int id, UUID token, @Nullable Audience audience) {
        super(TYPE.get(), id);
        this.token = token;
        this.audience = audience;
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.MENU, ID,
                () -> IMenuTypeExtension.create((id, inventory, buf) -> new RilgarHostMenu(id, buf.readUUID(), null)));
    }

    static boolean open(ServerPlayer player, RilgarRaceHost host) {
        if (player.containerMenu != player.inventoryMenu || !host.canInteract(player)
                || !player.connection.hasChannel(RilgarHostSelection.TYPE)) return false;
        if (!RilgarRaceLobby.available(player, host)) {
            showDenial(player, RilgarRaceLobby.Status.INVALID_HOST);
            return false;
        }
        var token = UUID.randomUUID();
        var audience = new Audience(player, player.connection, host, player.server.getTickCount());
        player.stopUsingItem();
        return player.openMenu(new SimpleMenuProvider(
                (id, inventory, owner) -> new RilgarHostMenu(id, token, audience),
                RilgarRaceHost.label()), buffer -> buffer.writeUUID(token)).isPresent();
    }

    public UUID token() { return token; }

    @Override public boolean stillValid(Player player) {
        if (audience == null) return true; // Client closes with the native server container.
        return !consumed && audience.player == player && audience.player.connection == audience.connection
                && audience.player.server.getTickCount() - audience.openedAt < TIMEOUT
                && audience.host.canInteract(audience.player);
    }

    void select(ServerPlayer player, RilgarHostSelection selection) {
        if (audience == null || audience.player != player || player.containerMenu != this
                || consumed || !token.equals(selection.token())) return;
        boolean valid = stillValid(player);
        consumed = true;
        player.closeContainer();
        // Close before handing off so the race application can open its own UI, if any.
        if (valid && audience.host.canInteract(player) && player.connection == audience.connection
                && player.containerMenu == player.inventoryMenu) {
            showDenial(player, RilgarRaceLobby.open(player, audience.host, selection.mode()).status());
        }
    }

    private static void showDenial(ServerPlayer player, RilgarRaceLobby.Status status) {
        String message = switch (status) {
            case OPEN, JOINED, LEFT, STARTED -> null;
            case INVALID_HOST -> "Race Girl is unavailable. Try again at the race booth.";
            case STALE -> "That race is no longer available. Talk to Race Girl to try again.";
            case BUSY -> "The hoverboard race is busy. Try again in a moment.";
            case NOT_OWNER -> "Only the lobby owner can start the race.";
            case NOT_ENOUGH_RIDERS -> "At least two riders are needed for a Friends race.";
            case FULL -> "The Friends lobby is full.";
            case UNSAFE -> "The race grid is blocked or not ready. Try again in a moment.";
            case MOUNT_DENIED -> "The race board could not be mounted. Talk to Race Girl to try again.";
            case ORIGINAL_UNAVAILABLE -> "The verified Original Rilgar race routes or terrain are unavailable.";
        };
        if (message != null) {
            player.displayClientMessage(Component.translatableWithFallback(
                    "menu.racmc.rilgar_race.denied." + status.name().toLowerCase(Locale.ROOT), message), true);
        }
    }

    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }

    @Override public void removed(Player player) {
        consumed = true;
        super.removed(player);
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID)
    public static final class Lifecycle {
        private Lifecycle() {}

        @SubscribeEvent
        public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
            if (event.getEntity() instanceof ServerPlayer player && player.containerMenu instanceof RilgarHostMenu) {
                player.closeContainer();
            }
        }
    }
}
