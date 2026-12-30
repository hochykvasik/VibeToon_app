package com.vibetoon

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Туториал 2D-контроллера: шаг «Что записывает контроллер» перечисляет то, что ключ реально пишет, и честно говорит про прозрачность. */
class Release0901TutorialTest {

    private fun file(p: String): File = listOf(File(p), File("app/$p")).first { it.exists() }

    @Test fun eyeLessonDescribesWhatTheKeyRecords() {
        val t = file("src/main/java/com/vibetoon/ui/projects/TutorialsScreen.kt").readText()
        val i = t.indexOf("\"2D-контроллер: живой глаз\"")
        val lesson = t.substring(i, t.indexOf("    Tutorial(", i))
        val step = lesson.substringAfter("TutorialStep(\"Что записывает контроллер\"").substringBefore("TutorialStep(\"Контроллер моргания\"")
        for (w in listOf("форму сетки и пины", "положение, масштаб, поворот", "Warp и Перспективу слоёв и групп", "прозрачность (opacity)"))
            assertTrue(w, step.contains(w))
        assertTrue("шаг стоит до контроллера моргания и после ADD KEY", lesson.indexOf("Ключи взгляда: ADD KEY") < lesson.indexOf("Что записывает контроллер"))
        // 0.9.0: правило записи - открытое окно пишет в контроллер, полностью закрытое - на таймлайн
        val rule = lesson.substringAfter("TutorialStep(\"Куда пишется правка\"").substringBefore("TutorialStep(\"Контроллер моргания\"")
        assertTrue("правило: окно открыто", rule.contains("окно 2D-контроллера открыто"))
        assertTrue("правило: полностью закрытое окно", rule.contains("полностью закрыто"))
    }
}
