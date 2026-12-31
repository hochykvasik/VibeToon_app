package com.vibetoon

import com.vibetoon.domain.project.CelFileRevisions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Этап 1: ревизия файла cel-слоя в составе ключа публикации загрузки слота. */
class CelFileRevisionsTest {

    @Test fun revisionStartsAtZeroAndBumpsMonotonically() {
        val r = CelFileRevisions()
        assertEquals(0, r.revisionOf("assets/cel_a.png"))
        assertTrue(r.isCurrent("assets/cel_a.png", 0))
        assertEquals(1, r.bump("assets/cel_a.png"))
        assertFalse(r.isCurrent("assets/cel_a.png", 0))
        assertTrue(r.isCurrent("assets/cel_a.png", 1))
        assertEquals(2, r.bump("assets/cel_a.png"))
    }

    @Test fun revisionsAreIndependentPerFileAndFrame() {
        val r = CelFileRevisions()
        r.bump("assets/cel_frame1.png")
        // Запись файла другого кадра не инвалидирует загрузку этого кадра.
        assertTrue(r.isCurrent("assets/cel_frame2.png", 0))
        assertEquals(0, r.revisionOf("assets/cel_frame2.png"))
        assertFalse(r.isCurrent("assets/cel_frame1.png", 0))
    }

    @Test fun forgetAndClearResetRevisions() {
        val r = CelFileRevisions()
        r.bump("assets/cel_a.png"); r.bump("assets/cel_b.png")
        r.forget("assets/cel_a.png")
        assertEquals(0, r.revisionOf("assets/cel_a.png"))
        assertEquals(1, r.revisionOf("assets/cel_b.png"))
        r.clear()
        assertEquals(0, r.revisionOf("assets/cel_b.png"))
    }
}
