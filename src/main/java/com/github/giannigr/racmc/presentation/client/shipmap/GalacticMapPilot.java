package com.github.giannigr.racmc.presentation.client.shipmap;

import com.github.giannigr.racmc.gameplay.ship.Rac1TravelShip;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;

record GalacticMapPilot(ClientPacketListener connection, ClientLevel level, LocalPlayer player,
                        Rac1TravelShip ship, int entityId, UUID uuid, int session) {
    static GalacticMapPilot current(Minecraft minecraft) {
        var connection = minecraft.getConnection();
        var level = minecraft.level;
        var player = minecraft.player;
        if (connection == null || !connection.getConnection().isConnected()
                || level == null || player == null || player.connection != connection || player.level() != level
                || !player.isAlive() || player.isSpectator()
                || !(player.getVehicle() instanceof Rac1TravelShip ship) || ship.level() != level
                || !ship.isAlive() || ship.getFirstPassenger() != player
                || ship.accessPhase() != Rac1TravelShip.AccessPhase.PILOTING || ship.seatSession() == 0) {
            return null;
        }
        return new GalacticMapPilot(connection, level, player, ship, ship.getId(), ship.getUUID(), ship.seatSession());
    }

    boolean matches(GalacticMapPilot other) {
        return other != null && connection == other.connection && level == other.level && player == other.player
                && ship == other.ship && entityId == other.entityId && uuid.equals(other.uuid)
                && session == other.session;
    }

    Seat seat() {
        return new Seat(entityId, uuid, session);
    }
}
