package com.github.giannigr.racmc.content.shifty;

import static com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Action.*;
import static com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Status.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Command;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Opened;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Quote;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Reply;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.Test;

final class ShiftySaleNetworkTest {
    private static final UUID TOKEN = UUID.fromString("ca333121-cd7b-4ace-86b7-e16bb9e86ebe");
    private static final UUID TARGET = UUID.fromString("91752a9b-0eec-4041-8176-05990e4f4847");

    @Test void openingAndReceiptPreserveActorAndAuthoritativeTerms() {
        assertRoundTrip(Opened.CODEC, new Opened(TOKEN, 918, TARGET));
        var quote = new Quote(TARGET, 150_000, 25, 4_000_000_000L);
        assertRoundTrip(Reply.CODEC, new Reply(TOKEN, 1, QUOTED, quote));
        assertRoundTrip(Reply.CODEC, new Reply(TOKEN, 2, PURCHASED, quote));
        assertRoundTrip(Reply.CODEC, new Reply(TOKEN, 0, INVALID_SESSION, null));
        assertRoundTrip(Command.CODEC, new Command(TOKEN, 1, QUOTE, null));
        assertRoundTrip(Command.CODEC, new Command(TOKEN, 2, CANCEL_QUOTE, TARGET));
        assertRoundTrip(Command.CODEC, new Command(TOKEN, ShiftySaleNetwork.MAX_REQUESTS + 1, CLOSE, null));
    }

    @Test void invalidIntentAndReceiptShapesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Command(TOKEN, 0, QUOTE, null));
        assertThrows(IllegalArgumentException.class,
                () -> new Command(TOKEN, ShiftySaleNetwork.MAX_REQUESTS + 1, CONFIRM, TARGET));
        assertThrows(IllegalArgumentException.class, () -> new Command(TOKEN, 1, QUOTE, TARGET));
        assertThrows(IllegalArgumentException.class, () -> new Command(TOKEN, 1, CONFIRM, null));
        assertThrows(IllegalArgumentException.class, () -> new Quote(TARGET, 1, 25, 300));
        assertThrows(IllegalArgumentException.class, () -> new Quote(TARGET, 150_000, 26, 300));
        assertThrows(IllegalArgumentException.class, () -> new Reply(TOKEN, 1, PURCHASED, null));
        assertThrows(IllegalArgumentException.class, () -> new Reply(TOKEN, 0, CLOSED, null));
    }

    @Test void invalidWireActionAndTruncatedConfirmationAreRejected() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeUUID(TOKEN);
            buffer.writeVarLong(2);
            buffer.writeByte(255);
            assertThrows(DecoderException.class, () -> Command.CODEC.decode(buffer));
            buffer.clear();
            buffer.writeUUID(TOKEN);
            buffer.writeVarLong(2);
            buffer.writeByte(CONFIRM.ordinal());
            assertThrows(IndexOutOfBoundsException.class, () -> Command.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    private static <T> void assertRoundTrip(StreamCodec<FriendlyByteBuf, T> codec, T value) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buffer, value);
            assertEquals(value, codec.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }
}
