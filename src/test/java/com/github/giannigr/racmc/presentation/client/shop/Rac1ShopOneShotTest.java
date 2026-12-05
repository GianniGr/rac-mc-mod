package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.games.rac1.asset.pda.Rac1PdaRemoteAudio.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class Rac1ShopOneShotTest {
    private static Rac1AudioCatalog.Clip clip(int id,boolean repeat,int loopStart) {
        return new Rac1AudioCatalog.Clip(new byte[56],22050,new byte[32],new byte[12],new byte[40],
                "0".repeat(64),"0".repeat(64),id,loopStart,28,repeat);
    }
    @Test void privateOneShotCancellationDoesNotCloseAnotherScenesStream() throws Exception {
        var a=new Rac1ShopOneShot(clip(75,false,-1),PURCHASE);
        var b=new Rac1ShopOneShot(clip(75,false,-1),PURCHASE);
        assertFalse(a.isLooping()); assertTrue(a.isRelative());
        var first=a.getStream(null,null,false).join();
        var second=b.getStream(null,null,false).join();
        a.close(); a.close();
        assertTrue(a.isStopped()); assertFalse(b.isStopped());
        assertEquals(0,first.read(128).remaining());
        assertEquals(56,second.read(128).remaining());
        b.close();
    }
    @Test void wrongCueAndLoopingFallbackAreRefused() {
        assertThrows(IllegalArgumentException.class,() -> new Rac1ShopOneShot(clip(68,false,-1),DENIED));
        assertThrows(IllegalArgumentException.class,() -> new Rac1ShopOneShot(clip(70,true,0),DENIED));
        assertThrows(IllegalArgumentException.class,() -> new Rac1ShopOneShot(clip(70,false,-1),PURCHASE));
        assertThrows(IllegalArgumentException.class,() -> new Rac1ShopOneShot(clip(75,true,0),PURCHASE));
        assertThrows(IllegalArgumentException.class,() -> new Rac1ShopOneShot(clip(70,false,-1),CURSOR));
        assertThrows(IllegalArgumentException.class,() -> new Rac1ShopOneShot(clip(69,true,0),CURSOR));
    }
    @Test void cursorIsRelativeAndDoesNotOwnDenialOrPurchaseStreams() throws Exception {
        var cursor=new Rac1ShopOneShot(clip(69,false,-1),CURSOR);
        var denial=new Rac1ShopOneShot(clip(70,false,-1),DENIED);
        var purchase=new Rac1ShopOneShot(clip(75,false,-1),PURCHASE);
        try {
            assertTrue(cursor.isRelative());
            assertFalse(cursor.isLooping());
            assertNotEquals(cursor.getLocation(),denial.getLocation());
            assertNotEquals(cursor.getLocation(),purchase.getLocation());
            cursor.close();
            assertEquals(0,cursor.getStream(null,null,false).join().read(128).remaining());
            assertEquals(56,denial.getStream(null,null,false).join().read(128).remaining());
            assertEquals(56,purchase.getStream(null,null,false).join().read(128).remaining());
        } finally {
            cursor.close();
            denial.close();
            purchase.close();
        }
    }
}
