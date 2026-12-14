package app.vdvoem.widget.photos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PhotoImagesTest {
    @Test fun landscapeFitAndCropKeepAspectAndCenter() {
        assertEquals(Placement(0f, 25f, 100f, 50f), place(400, 200, 100, 100, false))
        assertEquals(Placement(-50f, 0f, 200f, 100f), place(400, 200, 100, 100, true))
        assertEquals(Placement(25f, 0f, 50f, 100f), place(200, 400, 100, 100, false))
        assertEquals(Placement(0f, -50f, 100f, 200f), place(200, 400, 100, 100, true))
    }

    @Test fun panoramaAndInvalidInput() {
        assertEquals(8, photoSample(16_000, 1000, 1280))
        assertEquals(1, photoSample(300, 400, 1280))
        assertFailsWith<IllegalArgumentException> { photoSample(-1, 0, 1280) }
    }

    @Test fun mirroredAndRotatedCameraImages() {
        assertEquals(Orientation(90, true), orientation(5))
        assertEquals(Orientation(90, false), orientation(6))
        assertEquals(Orientation(270, true), orientation(7))
        assertEquals(Orientation(270, false), orientation(8))
        assertEquals(Orientation(0, false), orientation(0))
    }
}
