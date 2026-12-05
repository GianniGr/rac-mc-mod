package com.github.giannigr.racmc.games.rac1.asset.novalis;

import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.require;
import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.slice;
import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.u8;
import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.view;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1MobyPlacement;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The standalone room's verified baked shell and separate class-304 case placements. */
public final class NovalisRoomCollision {
    private static final int CASE_CLASS = 304;
    private static final int FIRST_CASE = 298;
    private static final int CASE_COUNT = 10;
    private static final int SHELL_FACES = 192;
    private static final int CASE_FACES = 96;
    private static final int PLACEMENT_BYTES = 0x78;

    private NovalisRoomCollision() {}

    public static int offerIndex(int triangleId) {
        int face = triangleId - SHELL_FACES;
        return face < 0 || face >= CASE_FACES * CASE_COUNT ? -1 : CASE_COUNT - 1 - face / CASE_FACES;
    }

    public static Rac1StaticCollision.Result load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var media = NovalisRoomMedia.read(lease);
        var placements = Rac1MobyPlacement.table(media.source());
        var pad = NovalisRoomProps.pad(media.gameplay(), placements);
        var transform = NovalisGoldRoom.COLLISION_TRANSFORM;
        require(transform.sourceToWorld(pad.x(), pad.y(), pad.z()).distanceToSqr(NovalisGoldRoom.PAD_POSITION) < 1e-8,
                "Unexpected return pad placement");
        var props = cases(media, placements);
        var profile = new Rac1CollisionProfile(transform, Set.of(4, 8, 9, 10, 12, 31), false);
        var collision = Rac1StaticCollision.load(lease, 1, profile,
                new AABB(-1, 63, -3, 15, 70, 13), props);
        require(collision.mesh().size() == SHELL_FACES + props.size() && collision.waterFaces().isEmpty()
                && collision.census().heroGroups() == 0, "Unexpected baked room shell");
        return collision;
    }

    private static List<Rac1StaticCollision.PlacedFace> cases(NovalisRoomMedia media, ByteBuffer placements)
            throws AssetFormatException {
        var entry = media.coreIndex().mobyClass(CASE_CLASS);
        require(entry != null && entry.offset() > 0, "Missing case class");
        var model = slice(view(media.coreBytes()), entry.offset(), media.coreIndex().blockSize(entry.offset()));
        require(model.remaining() >= 0x28, "Truncated case model header");
        int offset = model.getInt(0x10);
        require(offset >= 0x28, "Missing case collision");
        var data = slice(model, offset, model.limit() - offset);
        require(data.remaining() >= 16, "Truncated case collision header");
        int faceBytes = data.getInt(8);
        int vertexBytes = data.getInt(12);
        require(data.getInt(0) == 0 && data.getInt(4) == 0
                        && vertexBytes == 62 * 8 && faceBytes == CASE_FACES * 4
                        && data.remaining() >= 16 + vertexBytes + faceBytes,
                "Unexpected rigid case collision sections");
        float scale = model.getFloat(0x24) / 1024;
        require(scale > 0 && scale <= 1, "Invalid case collision model scale");
        var triangles = new ArrayList<Rac1StaticCollision.PlacedFace>(CASE_COUNT * CASE_FACES);
        for (int i = 0; i < CASE_COUNT; i++) {
            verifyOffer(media.gameplay(), placements, FIRST_CASE + i, CASE_COUNT - 1 - i);
            var placement = NovalisRoomProps.Placement.read(placements, FIRST_CASE + i, CASE_CLASS);
            var vertices = new Vec3[vertexBytes / 8];
            for (int vertex = 0; vertex < vertices.length; vertex++) {
                int at = 16 + vertex * 8;
                var p = placement.rotate(data.getShort(at) * scale, data.getShort(at + 2) * scale,
                        data.getShort(at + 4) * scale);
                vertices[vertex] = NovalisGoldRoom.COLLISION_TRANSFORM.sourceToWorld(
                        placement.x() + p[0] * placement.scale(), placement.y() + p[1] * placement.scale(),
                        placement.z() + p[2] * placement.scale());
            }
            for (int at = 16 + vertexBytes; at < 16 + vertexBytes + faceBytes; at += 4) {
                int a = u8(data, at), b = u8(data, at + 1), c = u8(data, at + 2);
                int type = u8(data, at + 3);
                require(a < vertices.length && b < vertices.length && c < vertices.length && type == 127,
                        "Invalid case collision face");
                triangles.add(new Rac1StaticCollision.PlacedFace(new Triangle(vertices[a], vertices[c], vertices[b]), type));
            }
        }
        return triangles;
    }

    private static void verifyOffer(ByteBuffer gameplay, ByteBuffer placements, int placement, int offer)
            throws AssetFormatException {
        int table = gameplay.getInt(0x54);
        int data = gameplay.getInt(0x58);
        int index = placements.getInt(placement * PLACEMENT_BYTES + 0x58);
        require(table > 0 && data > 0 && index >= 0 && fits(gameplay, table + 8L * index, 8),
                "Missing case offer mapping");
        int row = table + 8 * index;
        int offset = gameplay.getInt(row);
        require(offset >= 0 && gameplay.getInt(row + 4) == 0x50 && fits(gameplay, data + (long) offset, 0x50)
                && gameplay.getInt(data + offset + 0x40) == offer, "Unexpected case offer mapping");
    }
}
