package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.devastator.Rac1DevastatorModels;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopNormalGeometry;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopPreviewSource;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Original item-11 monitor, weapon actor and independent ammo actor placements, in source axes. */
public record Rac1DevastatorShopArt(Rac1ShopPreviewSource.Actor launcher, Rac1ShopPreviewSource.Actor ammo,
                                  float[] panel, float[] weaponHolo, float[] ammoHolo, int nameId) {
    public static final int ITEM = 11;
    public static final int ICON = 60011;

    public Rac1DevastatorShopArt {
        panel = panel.clone();
        weaponHolo = weaponHolo.clone();
        ammoHolo = ammoHolo.clone();
    }
    @Override public float[] panel() { return panel.clone(); }
    @Override public float[] weaponHolo() { return weaponHolo.clone(); }
    @Override public float[] ammoHolo() { return ammoHolo.clone(); }

    public static Rac1DevastatorShopArt read(Rac1LevelAssets level, byte[] overlay, boolean pal) throws Exception {
        var item = row(overlay, pal ? 0x179fc0 : 0x179f40, 0x4c);
        var panel = row(overlay, 0x1c8d90 + (pal ? 0x280 : 0), 0x30);
        var weapon = row(overlay, 0x1c9db0 + (pal ? 0x280 : 0), 0x30);
        var ammo = row(overlay, 0x1c9480 + (pal ? 0x280 : 0), 0x40);
        int launcherId = Rac1DevastatorModels.LAUNCHER, ammoId = Rac1DevastatorModels.AMMO_PICKUP;
        int name = item.getShort(0);
        if (name <= 0 || item.getInt(0x10) != launcherId || Short.toUnsignedInt(item.getShort(0x38)) != ICON
                || item.getShort(0x3a) != ammoId || ammo.getInt(0x20) != ammoId)
            throw new AssetFormatException("Unexpected Gadgetron Devastator item or actor identity");
        var launcher = Rac1ShopPreviewSource.actor(level, launcherId, Rac1DevastatorModels.readLauncher(level),
                Rac1ShopNormalGeometry.readDevastator(level, launcherId));
        var pickup = Rac1ShopPreviewSource.actor(level, ammoId, null,
                Rac1ShopNormalGeometry.readDevastator(level, ammoId));
        return new Rac1DevastatorShopArt(launcher, pickup, floats(panel, 8), floats(weapon, 12),
                floats(ammo, 8), name);
    }

    private static ByteBuffer row(byte[] overlay, int base, int stride) throws AssetFormatException {
        return ByteBuffer.wrap(Rac1HudImporter.overlayRange(overlay, base + ITEM * stride, stride))
                .order(ByteOrder.LITTLE_ENDIAN);
    }

    private static float[] floats(ByteBuffer row, int count) throws AssetFormatException {
        float[] values = new float[count];
        for (int i = 0; i < count; i++) {
            values[i] = row.getFloat(i * Float.BYTES);
            if (!Float.isFinite(values[i])) throw new AssetFormatException("Invalid Devastator shop placement");
        }
        return values;
    }
}
