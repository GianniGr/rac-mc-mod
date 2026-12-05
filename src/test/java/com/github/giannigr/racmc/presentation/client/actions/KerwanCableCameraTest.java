package com.github.giannigr.racmc.presentation.client.actions;

import static net.minecraft.client.CameraType.FIRST_PERSON;
import static net.minecraft.client.CameraType.THIRD_PERSON_BACK;
import static net.minecraft.client.CameraType.THIRD_PERSON_FRONT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class KerwanCableCameraTest {
    @Test
    void grabUsesRearViewAndKeepsItThroughTheAirborneExitUntilLanding() {
        var ride = new KerwanCableCamera.RideView();
        assertEquals(THIRD_PERSON_BACK, ride.update(THIRD_PERSON_FRONT, true, false));
        assertEquals(THIRD_PERSON_BACK, ride.update(THIRD_PERSON_BACK, true, false));
        assertEquals(THIRD_PERSON_BACK, ride.update(THIRD_PERSON_BACK, false, false));
        assertEquals(FIRST_PERSON, ride.update(THIRD_PERSON_BACK, false, true));

        assertEquals(THIRD_PERSON_BACK, ride.update(THIRD_PERSON_BACK, true, false));
        assertEquals(FIRST_PERSON, ride.update(THIRD_PERSON_BACK, false, true));
    }

    @Test
    void manualPerspectiveWinsAndAnInterruptedRideRestoresItsOriginalView() {
        var ride = new KerwanCableCamera.RideView();
        assertEquals(THIRD_PERSON_BACK, ride.update(FIRST_PERSON, true, false));
        assertEquals(THIRD_PERSON_FRONT, ride.update(THIRD_PERSON_FRONT, true, false));
        assertEquals(THIRD_PERSON_FRONT, ride.update(THIRD_PERSON_FRONT, false, true));

        assertEquals(THIRD_PERSON_BACK, ride.update(THIRD_PERSON_FRONT, true, false));
        assertEquals(THIRD_PERSON_FRONT, ride.cancel(THIRD_PERSON_BACK));
    }
}
