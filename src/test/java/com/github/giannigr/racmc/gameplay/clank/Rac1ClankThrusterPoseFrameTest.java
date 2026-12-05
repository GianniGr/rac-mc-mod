package com.github.giannigr.racmc.gameplay.clank;

import static org.junit.jupiter.api.Assertions.*;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

class Rac1ClankThrusterPoseFrameTest {
    @Test void wireRetainsOriginalFractionAndRejectsTrailingOrMalformedData() {
        var frame=new Rac1ClankThrusterPoseFrame(UUID.randomUUID(),2,3,4,9,1.2619374f,1);
        var wire=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            var codec=Rac1ClankThrusterPoseFrame.CODEC;
            codec.encode(wire,frame);
            assertEquals(Rac1ClankThrusterPoseFrame.BYTES,wire.readableBytes());
            assertEquals(frame,codec.decode(wire));
            wire.readerIndex(0);
            wire.writeByte(0);
            assertThrows(IllegalArgumentException.class,()->codec.decode(wire));
            wire.writerIndex(Rac1ClankThrusterPoseFrame.BYTES);
            wire.setFloat(44,Float.NaN);
            assertThrows(IllegalArgumentException.class,()->codec.decode(wire));
        }finally{wire.release();}
        assertThrows(IllegalArgumentException.class,()->new Rac1ClankThrusterPoseFrame(frame.actor(),2,3,4,9,14,1));
        assertThrows(IllegalArgumentException.class,()->new Rac1ClankThrusterPoseFrame(frame.actor(),2,3,4,9,-1,1));
        assertThrows(IllegalArgumentException.class,()->new Rac1ClankThrusterPoseFrame(frame.actor(),2,3,4,9,1,.8f));
    }

    @Test void actorAndCurrentTrackersOnlyWithNegotiatedChannelIncludingLateTracking() {
        var sent=new ArrayList<String>();
        var actor="actor";
        var capable="tracker";
        var legacy="legacy";
        var late="late";
        Rac1ClankActionAudioServer.recipients(actor,List.of(actor,capable,legacy),
                target->!target.equals(legacy),sent::add);
        assertEquals(List.of(actor,capable),sent);
        sent.clear();
        Rac1ClankActionAudioServer.recipients(actor,List.of(legacy,late),
                target->!target.equals(legacy)&&!target.equals(actor),sent::add);
        assertEquals(List.of(late),sent);
    }
}
