package com.vibetoon

import com.vibetoon.domain.anim.GroupTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Переключатель «Ключи вместе с папкой»: значение по умолчанию, гейт протяжки, пункт настроек и переводы. */
class KeysFollowFolderTest {
    private fun read(path: String) = File(path).readText()

    @Test fun defaultKeepsOldBehaviourKeysFollow() {
        assertEquals(true, GroupTimeline.KEYS_FOLLOW_DEFAULT)
        assertEquals(true, GroupTimeline.keysFollow(null))
        assertEquals(false, GroupTimeline.keysFollow(false))
    }

    @Test fun settingsStoreTheSamePreference() {
        val theme = read("src/main/java/com/vibetoon/ui/theme/AppTheme.kt")
        assertTrue(theme.contains("var groupKeysFollow by mutableStateOf(p.getBoolean(com.vibetoon.domain.anim.GroupTimeline.KEYS_FOLLOW_PREF"))
        assertTrue(theme.contains("fun saveGroupKeys()"))
    }

    @Test fun settingsDialogShowsSwitchInGeneral() {
        val dialog = read("src/main/java/com/vibetoon/ui/shell/SettingsDialog.kt")
        assertTrue(dialog.contains("\"Vector Workflow\", \"Auto-Add Keyframes\", \"Keys Follow Folder\""))
        assertTrue(dialog.contains("item.title == \"Keys Follow Folder\" && st != null) Switch(checked = st.groupKeysFollow"))
        assertTrue(dialog.contains("\"Keys Follow Folder\" to \"Ключи вместе с папкой\""))
    }

    @Test fun dragGroupEdgeRetimesKeysOnlyWhenEnabled() {
        val vm = read("src/main/java/com/vibetoon/ui/MainViewModel.kt")
        val start = vm.indexOf("private fun dragGroupEdge(")
        val body = vm.substring(start, vm.indexOf("\n    }\n", start))
        val gate = body.indexOf("if (groupKeysFollow()) {")
        assertTrue(gate > 0)
        assertTrue(body.indexOf("KeyFollow.rescaleLayers(") > gate)
        assertTrue(vm.contains("getBoolean(com.vibetoon.domain.anim.GroupTimeline.KEYS_FOLLOW_PREF"))
    }

    @Test fun newStringsHaveTranslationsInAllLanguages() {
        val pairs2 = read("../tools/i18n/pairs2.py")
        val zh = read("../tools/i18n/pairs_zh.py")
        val ja = read("../tools/i18n/pairs_ja.py")
        assertTrue(pairs2.contains("Ключи вместе с папкой|Keys Follow Folder"))
        assertTrue(zh.contains("Keys Follow Folder|关键帧跟随文件夹"))
        assertTrue(ja.contains("Keys Follow Folder|フォルダーに合わせてキーを移動"))
    }
}
