package app.vdvoem.widget.drawing

import kotlin.test.*

class RenderDrawingTest {
    @Test fun rejectsBeforeBitmapAllocation() {
        assertNull(renderDrawing("{}", 320))
        assertNull(renderDrawing("""{"v":1,"bg":0,"ink":"ABABAAAA"}""", -1))
        assertEquals(640, drawingSide(Int.MAX_VALUE))
        assertEquals(213, drawingSide(213))
    }
}
