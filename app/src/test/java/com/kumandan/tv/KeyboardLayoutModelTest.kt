package com.kumandan.tv

import com.kumandan.tv.browser.BrowserSmartNav
import com.kumandan.tv.keyboard.KeyboardLayoutModel
import com.kumandan.tv.keyboard.KeyboardLayoutModel.KeyAction
import com.kumandan.tv.keyboard.KeyboardLayoutModel.KeyboardMode
import com.kumandan.tv.keyboard.KeyboardLayoutModel.NavDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutModelTest {

    @Test
    fun allKeyboardModesAndChipsContainZeroEmojis() {
        for (mode in KeyboardMode.entries) {
            val rows = KeyboardLayoutModel.buildRows(mode, "ARA")
            for (row in rows) {
                for (spec in row) {
                    assertFalse(
                        "Key label must be emoji-free: ${spec.label}",
                        KeyboardLayoutModel.containsEmojiOrPictograph(spec.label)
                    )
                    assertFalse(
                        "Key output must be emoji-free: ${spec.output}",
                        KeyboardLayoutModel.containsEmojiOrPictograph(spec.output)
                    )
                }
            }
        }
        val chips = KeyboardLayoutModel.quickChipsFor(isUrlField = true, isPasswordField = false) +
            KeyboardLayoutModel.quickChipsFor(isUrlField = false, isPasswordField = false)
        for (chip in chips) {
            assertFalse(KeyboardLayoutModel.containsEmojiOrPictograph(chip))
        }
    }

    @Test
    fun dpadNavigationWrapsHorizontallyAndMapsProportionallyAcrossWideSpaceBar() {
        val rows = KeyboardLayoutModel.buildRows(KeyboardMode.LETTERS_LOWER, "GİT")

        // Left from column 0 wraps to last key in the same row
        assertEquals(0 to rows[0].lastIndex, KeyboardLayoutModel.moveFocus(rows, 0, 0, NavDir.LEFT))
        // Right from last key wraps back to column 0
        assertEquals(1 to 0, KeyboardLayoutModel.moveFocus(rows, 1, rows[1].lastIndex, NavDir.RIGHT))

        // Bottom row SPACE key is at index 2; pressing DOWN from center letter ('b', index 5 in row 2) hits SPACE
        val downFromCenter = KeyboardLayoutModel.moveFocus(rows, 2, 5, NavDir.DOWN)
        assertEquals(3, downFromCenter.first)
        assertEquals(KeyAction.SPACE, rows[downFromCenter.first][downFromCenter.second].action)

        // Pressing UP from SPACE hits middle region of row 2
        val upFromSpace = KeyboardLayoutModel.moveFocus(rows, 3, 2, NavDir.UP)
        assertEquals(2, upFromSpace.first)
        assertTrue(upFromSpace.second in 4..6)
    }

    @Test
    fun contextChipsMatchUrlSearchAndPasswordFields() {
        val urlChips = KeyboardLayoutModel.quickChipsFor(isUrlField = true, isPasswordField = false)
        assertTrue(urlChips.contains("https://"))
        assertTrue(urlChips.contains(".nl"))
        assertTrue(urlChips.contains(".to"))

        val searchChips = KeyboardLayoutModel.quickChipsFor(isUrlField = false, isPasswordField = false)
        assertTrue(searchChips.contains("izle"))
        assertTrue(searchChips.contains("türkçe dublaj"))
        assertTrue(searchChips.contains("1080p"))

        val pwChips = KeyboardLayoutModel.quickChipsFor(isUrlField = false, isPasswordField = true)
        assertTrue(pwChips.isEmpty())
    }

    @Test
    fun browserSmartNavParsesJsResponsesCleanly() {
        val moved = BrowserSmartNav.parseMoveResult("\"{\\\"status\\\":\\\"moved\\\",\\\"tag\\\":\\\"A\\\",\\\"xRatio\\\":0.32,\\\"yRatio\\\":0.61}\"")
        assertEquals(BrowserSmartNav.MoveStatus.MOVED, moved.status)
        assertEquals("A", moved.tag)
        assertEquals(0.32f, moved.xRatio, 0.01f)

        val topEdge = BrowserSmartNav.parseMoveResult("\"{\\\"status\\\":\\\"top_edge\\\"}\"")
        assertEquals(BrowserSmartNav.MoveStatus.TOP_EDGE, topEdge.status)

        val activateInput = BrowserSmartNav.parseActivateResult("\"{\\\"action\\\":\\\"input\\\",\\\"value\\\":\\\"matrix\\\",\\\"hint\\\":\\\"Film ara\\\",\\\"inputType\\\":\\\"search\\\"}\"")
        assertEquals("input", activateInput.action)
        assertEquals("matrix", activateInput.value)
        assertEquals("search", activateInput.inputType)
    }

    @Test
    fun browserSmartNavSupportsPlayerFlagsHybridCommandsAndStreamingSelectors() {
        val playerMove = BrowserSmartNav.parseMoveResult(
            "\"{\\\"status\\\":\\\"moved\\\",\\\"tag\\\":\\\"IFRAME\\\",\\\"xRatio\\\":0.5,\\\"yRatio\\\":0.4,\\\"isPlayer\\\":true}\""
        )
        assertEquals(BrowserSmartNav.MoveStatus.MOVED, playerMove.status)
        assertTrue(playerMove.isPlayer)

        val scrolledDown = BrowserSmartNav.parseMoveResult("\"{\\\"status\\\":\\\"scrolled_down\\\"}\"")
        assertEquals(BrowserSmartNav.MoveStatus.SCROLLED_DOWN, scrolledDown.status)

        val playerActivate = BrowserSmartNav.parseActivateResult(
            "\"{\\\"action\\\":\\\"tap\\\",\\\"xRatio\\\":0.5,\\\"yRatio\\\":0.42,\\\"isPlayer\\\":true}\""
        )
        assertEquals("tap", playerActivate.action)
        assertTrue(playerActivate.isPlayer)

        val jsToggle = BrowserSmartNav.buildHybridPlayerCommandJs("toggle")
        assertTrue(jsToggle.contains("var c = 'toggle'"))
        assertTrue(jsToggle.contains("window.frames"))
        assertTrue(jsToggle.contains("return 'iframe'"))

        val jsFwd = BrowserSmartNav.buildHybridPlayerCommandJs("fwd")
        assertTrue(jsFwd.contains("var c = 'fwd'"))
        assertTrue(jsFwd.contains("currentTime"))

        val selectAct = BrowserSmartNav.parseActivateResult(
            "\"{\\\"action\\\":\\\"select\\\",\\\"selectTitle\\\":\\\"Kaynak\\\",\\\"options\\\":[{\\\"label\\\":\\\"Moly\\\",\\\"value\\\":\\\"/2/\\\",\\\"selected\\\":true}]}\""
        )
        assertEquals("select", selectAct.action)
        assertEquals(1, selectAct.selectOptions.size)
        assertEquals("Moly", selectAct.selectOptions[0].label)
        assertTrue(selectAct.selectOptions[0].selected)

        assertFalse("Generic [data-id] wrapper trap must not be in INTERACTIVE_SEL", BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS.contains("[data-id]"))
        assertTrue(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS.contains("button.alternative-link"))
        assertTrue(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS.contains(".video-toolbar select"))
        assertTrue(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS.contains("div#tv-spoox2 iframe"))
        assertTrue(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS.contains("__kumandanFocusAndActivatePlayer"))
        assertTrue(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS.contains("preparePlayerIframes"))
        assertTrue(BrowserSmartNav.SMART_NAV_BOOTSTRAP_JS.contains("turnstile"))

        val epLinks = BrowserSmartNav.parseEpisodeLinksResult(
            "\"{\\\"nextUrl\\\":\\\"https://www.dizibox.live/show-7-bolum/\\\",\\\"prevUrl\\\":\\\"javascript:void(0)\\\"}\""
        )
        assertEquals("https://www.dizibox.live/show-7-bolum/", epLinks.nextUrl)
        assertEquals(null, epLinks.prevUrl)
        assertTrue(BrowserSmartNav.buildFindEpisodeLinksJs().contains("sonraki bölüm"))
    }
}
