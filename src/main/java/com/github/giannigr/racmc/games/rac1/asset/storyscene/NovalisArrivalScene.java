package com.github.giannigr.racmc.games.rac1.asset.storyscene;

import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Measured L01 scene 5 directories for the two verified retail revisions. */
public final class NovalisArrivalScene {
    private NovalisArrivalScene() {}

    private static final StorySceneDescriptor NTSC = descriptor(Rac1DiscRevision.NTSC_U_V1_00,
            60, 96, 1508, 0x18, 1639888,
            new int[]{1641398, 1641418, 1641439, 1641460, 1641481, 1641502, 1641522, 1641543,
                    1641564, 1641593, 1641618, 1641638, 1641658, 1641679, 1641700, 1641724, 1641740},
            new int[]{127152, 126432, 127232, 129200, 131200, 130736, 130608, 130928,
                    129376, 128160, 130176, 131712, 131024, 130880, 128880, 95952});
    private static final StorySceneDescriptor PAL = descriptor(Rac1DiscRevision.PAL_V2_00,
            50, 80, 1256, 0x134, 1639998,
            new int[]{1641851, 1641868, 1641886, 1641904, 1641922, 1641940, 1641957, 1641975,
                    1641993, 1642018, 1642039, 1642057, 1642074, 1642092, 1642110, 1642131, 1642145},
            new int[]{106432, 105824, 106496, 108112, 109696, 109312, 109168, 109440,
                    108304, 107072, 108864, 109856, 109456, 109264, 107824, 80016});

    public static Optional<StorySceneDescriptor> forRevision(Rac1DiscRevision revision) {
        if (revision == NTSC.revision()) return Optional.of(NTSC);
        if (revision == PAL.revision()) return Optional.of(PAL);
        return Optional.empty();
    }

    private static StorySceneDescriptor descriptor(Rac1DiscRevision revision, int hz, int stride, int end,
            int directoryOffset, int englishSector, int[] sectors, int[] lengths) {
        var chunks = new ArrayList<StorySceneDescriptor.ChunkRange>();
        for (int i = 0; i < lengths.length; i++) {
            chunks.add(new StorySceneDescriptor.ChunkRange(sectors[i], sectors[i + 1] - sectors[i], lengths[i]));
        }
        var speech = new ArrayList<StorySceneDescriptor.SpeechRange>();
        for (int i = 0; i < 5; i++) {
            speech.add(new StorySceneDescriptor.SpeechRange(englishSector + i * 302, 302));
        }
        return new StorySceneDescriptor(revision, 1, 5, "Novalis arrival", hz, stride, end, directoryOffset,
                List.of(0, 10, 530, 1365), chunks, sectors[sectors.length - 1], speech, 44056);
    }
}
