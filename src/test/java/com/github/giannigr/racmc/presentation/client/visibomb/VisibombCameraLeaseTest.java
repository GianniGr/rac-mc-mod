package com.github.giannigr.racmc.presentation.client.visibomb;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisibombCameraLeaseTest {
    @Test void onlyExactNewLeaseStartsAndTokenCannotRebindAfterStop() {
        var lease = new VisibombViewLease();
        var first = UUID.randomUUID();
        var next = UUID.randomUUID();
        lease.refresh(first, 9, 0);
        assertFalse(lease.live(0));
        assertTrue(lease.start(first, 10, 0));
        assertFalse(lease.start(next, 11, 0));
        lease.refresh(next, 15, 5);
        assertFalse(lease.ends(next, 15));
        lease.refresh(first, 12, 6);
        assertFalse(lease.ends(first, 11));
        assertTrue(lease.ends(first, 12));
        lease.close();
        lease.refresh(first, 15, 7);
        assertFalse(lease.live(7));
        assertFalse(lease.start(first, 10, 7));
        assertTrue(lease.start(next, 16, 8));
        assertFalse(lease.ends(first, 17));
        assertEquals(next, lease.token());
    }

    @Test void expiryDoesNotRefreshAfterLeaseLostAndDuplicatesDoNotExtendIt() {
        var lease = new VisibombViewLease();
        var token = UUID.randomUUID();
        assertTrue(lease.start(token, 30, 2));
        lease.refresh(token, 30, 9);
        assertTrue(lease.live(10));
        assertFalse(lease.live(11));
        lease.refresh(token, 40, 11);
        assertFalse(lease.live(11));
        lease.close();
        assertFalse(lease.live(11));
    }
}
