package com.roxymayford.roxterm.ui.terminal

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.world.DEFAULT_WORLD_HEADER_HIDDEN
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit JUnit 5 untuk fungsi pembantu layar terminal (`buildLocalStubShellSpec`
 * dan pemuat aman pustaka native Termux).
 */
class TerminalScreenHelperTest {

    @Test
    fun `buildLocalStubShellSpec uses filesDir cwd, sets TERM and PATH, and includes resilient sleep command`() {
        val spec = buildLocalStubShellSpec("/data/user/0/com.roxymayford.roxterm/files")

        assertEquals("/system/bin/sh", spec.executablePath)
        assertEquals("/data/user/0/com.roxymayford.roxterm/files", spec.cwd)
        assertEquals(3, spec.args.size)
        assertEquals("/system/bin/sh", spec.args[0])
        assertEquals("-c", spec.args[1])

        val cmd = spec.args[2]
        assertTrue(cmd.contains("stty raw -echo >/dev/null 2>&1"))
        assertTrue(cmd.contains("/system/bin/sleep 86400"))
        assertTrue(cmd.contains("command -v sleep"))
        assertTrue(cmd.contains("while read -r _"))

        assertArrayEquals(
            arrayOf(
                "TERM=xterm-256color",
                "PATH=/system/bin:/vendor/bin:/product/bin"
            ),
            spec.env
        )
    }

    @Test
    fun `buildLocalStubShellSpec falls back to root cwd when filesDirPath is null or blank`() {
        assertEquals("/", buildLocalStubShellSpec(null).cwd)
        assertEquals("/", buildLocalStubShellSpec("").cwd)
        assertEquals("/", buildLocalStubShellSpec("   \t\n ").cwd)
    }

    @Test
    fun `buildLocalStubShellSpec trims surrounding whitespace from valid filesDirPath`() {
        val spec = buildLocalStubShellSpec("  /data/user/0/com.roxymayford.roxterm/files  ")

        assertEquals("/data/user/0/com.roxymayford.roxterm/files", spec.cwd)
    }

    @Test
    fun `LocalStubShellSpec implements structural equality and hashCode across array fields`() {
        val first = buildLocalStubShellSpec("/data/local/tmp")
        val second = buildLocalStubShellSpec("/data/local/tmp")
        val different = buildLocalStubShellSpec("/other/path")

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertNotEquals(first, different)
    }

    @Test
    fun `ensureTermuxNativeLibraryLoaded returns null on success and captures LinkageError without throwing`() {
        val loadedLibs = mutableListOf<String>()
        val okError = ensureTermuxNativeLibraryLoaded { libName ->
            loadedLibs.add(libName)
        }
        assertNull(okError)
        assertEquals(listOf("termux"), loadedLibs)

        val loggedMessages = mutableListOf<String>()
        SafeLogger.setSinkForTesting { _, _, message ->
            loggedMessages.add(message)
        }
        try {
            val captured = ensureTermuxNativeLibraryLoaded { _ ->
                throw UnsatisfiedLinkError("dlopen failed: 16 KB page alignment")
            }
            assertNotNull(captured)
            assertTrue(captured is UnsatisfiedLinkError)
            assertEquals(1, loggedMessages.size)
            assertTrue(loggedMessages[0].contains("libtermux", ignoreCase = true) || loggedMessages[0].contains("termux"))
        } finally {
            SafeLogger.setSinkForTesting(null)
        }
    }

    @Test
    fun `computeTerminalLayoutMode keeps two-row layout in tall portrait and single-row compact layout in landscape`() {
        val portrait = computeTerminalLayoutMode(
            isLandscape = false,
            availableHeightDp = 720f
        )
        assertFalse(portrait.isCompactTopBar)
        assertFalse(portrait.isSingleRowExtraKeys)
        assertTrue(portrait.shouldShowExtraKeys)

        val landscapeWithKeyboard = computeTerminalLayoutMode(
            isLandscape = true,
            availableHeightDp = 156f
        )
        assertTrue(landscapeWithKeyboard.isCompactTopBar)
        assertTrue(landscapeWithKeyboard.isSingleRowExtraKeys)
        assertTrue(landscapeWithKeyboard.shouldShowExtraKeys)
    }

    @Test
    fun `computeTerminalLayoutMode auto-hides extra keys on ultra-short landscape viewport unless overridden`() {
        val tinyAuto = computeTerminalLayoutMode(
            isLandscape = true,
            availableHeightDp = 96f
        )
        assertTrue(tinyAuto.isCompactTopBar)
        assertTrue(tinyAuto.isSingleRowExtraKeys)
        assertFalse(tinyAuto.shouldShowExtraKeys)

        val tinyForcedShown = computeTerminalLayoutMode(
            isLandscape = true,
            availableHeightDp = 96f,
            userExtraKeysOverride = true
        )
        assertTrue(tinyForcedShown.shouldShowExtraKeys)

        val landscapeForcedHidden = computeTerminalLayoutMode(
            isLandscape = true,
            availableHeightDp = 320f,
            userExtraKeysOverride = false
        )
        assertFalse(landscapeForcedHidden.shouldShowExtraKeys)
    }

    @Test
    fun `computeTerminalLayoutMode lowers auto-hide threshold when header is hidden`() {
        val visibleHeaderTiny = computeTerminalLayoutMode(
            isLandscape = true,
            availableHeightDp = 96f,
            isHeaderHidden = false
        )
        assertFalse(visibleHeaderTiny.shouldShowExtraKeys)

        val hiddenHeaderSameHeight = computeTerminalLayoutMode(
            isLandscape = true,
            availableHeightDp = 96f,
            isHeaderHidden = true
        )
        assertTrue(hiddenHeaderSameHeight.isCompactTopBar)
        assertTrue(hiddenHeaderSameHeight.isSingleRowExtraKeys)
        assertTrue(hiddenHeaderSameHeight.shouldShowExtraKeys)

        val hiddenHeaderExtremeTiny = computeTerminalLayoutMode(
            isLandscape = true,
            availableHeightDp = 68f,
            isHeaderHidden = true
        )
        assertFalse(hiddenHeaderExtremeTiny.shouldShowExtraKeys)
    }

    @Test
    fun `terminal and world screens hide top headers by default`() {
        assertTrue(DEFAULT_TERMINAL_HEADER_HIDDEN)
        assertTrue(DEFAULT_WORLD_HEADER_HIDDEN)
    }
}
