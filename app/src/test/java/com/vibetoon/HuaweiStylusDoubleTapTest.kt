package com.vibetoon
import com.vibetoon.domain.input.HuaweiStylusDoubleTap
import org.junit.Assert.*
import org.junit.Test
class HuaweiStylusDoubleTapTest {
 @Test fun disabledByDefaultAndRequiresCloseSecondTap(){ val d=HuaweiStylusDoubleTap(); d.enabled = true; d.action = HuaweiStylusDoubleTap.Action.UNDO; assertFalse(d.onStylusDown(100,0f,0f)); d.onStylusUp(100,0f,0f); assertFalse(d.onStylusDown(500,0f,0f)); d.onStylusUp(500,0f,0f); assertTrue(d.onStylusDown(700,10f,10f)); assertFalse(d.onStylusDown(800,10f,10f)) }
}
