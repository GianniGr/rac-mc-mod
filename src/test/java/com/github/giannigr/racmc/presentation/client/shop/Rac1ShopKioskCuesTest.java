package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.audio.PsAdpcm;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.games.rac1.asset.pda.Rac1PdaRemoteAudio.Role.CURSOR;
import static org.junit.jupiter.api.Assertions.*;

class Rac1ShopKioskCuesTest {
    private static final String HASH="2500b2b095f5d7526e7792bd391e25a1b44c53ff1daa939c4bffcba0c76a08af";

    @Test void onlyVerifiedNovalisCursorToneIsAdmitted() throws Exception {
        var tone=cursor(69,303,61,-1,false,HASH);
        assertEquals(1,CURSOR.slot());
        assertEquals(1708,tone.decoded().samples());
        assertEquals(22050f,tone.sampleRate());
        assertDoesNotThrow(() -> Rac1ShopKioskCues.verifyTone(CURSOR,tone));
        for (var wrong:new Rac1SoundBank.Tone[]{
                cursor(70,303,61,-1,false,HASH),cursor(69,304,61,-1,false,HASH),
                cursor(69,303,60,-1,false,HASH),cursor(69,303,61,-1,false,"0".repeat(64)),
                cursor(69,303,61,0,false,HASH),cursor(69,303,61,0,true,HASH)}) {
            assertThrows(IOException.class,() -> Rac1ShopKioskCues.verifyTone(CURSOR,wrong));
        }
    }

    private static Rac1SoundBank.Tone cursor(int cue,int grain,int frames,int loopStart,boolean repeat,String hash) {
        return new Rac1SoundBank.Tone(cue,grain,127,127,72,0,0,new byte[12],new byte[40],hash,
                new PsAdpcm.Decoded(new byte[frames*56],frames,loopStart,frames*28,repeat));
    }
}
