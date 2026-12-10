package com.roxymayford.roxterm.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class YggNotifierPolicyTest {

    @Test
    fun `themeFor maps download to CLOUD and upload to TREE`() {
        assertEquals(YggTheme.CLOUD, YggNotifier.themeFor(TransferKind.DOWNLOAD))
        assertEquals(YggTheme.TREE, YggNotifier.themeFor(TransferKind.UPLOAD))
    }

    @Test
    fun `channelIdFor maps each transfer kind to its notification channel`() {
        assertEquals(
            DownloadNotificationHelper.CHANNEL_ID,
            YggNotifier.channelIdFor(TransferKind.DOWNLOAD)
        )
        assertEquals(
            UploadNotificationHelper.CHANNEL_ID,
            YggNotifier.channelIdFor(TransferKind.UPLOAD)
        )
    }

    @Test
    fun `resolveCloudFrameIndex maps percent boundaries and DONE state`() {
        assertEquals(0, YggNotifier.resolveCloudFrameIndex(-1, TransferState.PROGRESS))
        assertEquals(0, YggNotifier.resolveCloudFrameIndex(0, TransferState.PROGRESS))
        assertEquals(0, YggNotifier.resolveCloudFrameIndex(9, TransferState.PROGRESS))
        assertEquals(1, YggNotifier.resolveCloudFrameIndex(10, TransferState.PROGRESS))
        assertEquals(4, YggNotifier.resolveCloudFrameIndex(42, TransferState.PROGRESS))
        assertEquals(9, YggNotifier.resolveCloudFrameIndex(99, TransferState.PROGRESS))
        assertEquals(10, YggNotifier.resolveCloudFrameIndex(100, TransferState.PROGRESS))
        assertEquals(10, YggNotifier.resolveCloudFrameIndex(150, TransferState.PROGRESS))
        assertEquals(10, YggNotifier.resolveCloudFrameIndex(0, TransferState.DONE))
    }

    @Test
    fun `resolveTreeStageIndex and resolveTreeStageLabel map growth stages and states`() {
        val cases = listOf(
            -1 to (0 to "Biji"),
            0 to (0 to "Biji"),
            19 to (0 to "Biji"),
            20 to (1 to "Tunas"),
            40 to (2 to "Bibit"),
            60 to (3 to "Pohon Muda"),
            80 to (4 to "Pohon Besar"),
            99 to (4 to "Pohon Besar"),
            100 to (5 to "Yggdrasil"),
            150 to (5 to "Yggdrasil")
        )
        for ((pct, expected) in cases) {
            assertEquals(expected.first, YggNotifier.resolveTreeStageIndex(pct, TransferState.PROGRESS))
            assertEquals(expected.second, YggNotifier.resolveTreeStageLabel(pct, TransferState.PROGRESS))
        }

        assertEquals(5, YggNotifier.resolveTreeStageIndex(10, TransferState.DONE))
        assertEquals("Yggdrasil", YggNotifier.resolveTreeStageLabel(10, TransferState.DONE))
        assertEquals("Layu", YggNotifier.resolveTreeStageLabel(42, TransferState.FAILED))
        assertEquals("Dibatalkan", YggNotifier.resolveTreeStageLabel(42, TransferState.CANCELLED))
        assertEquals(
            "Menyiapkan unggahan",
            YggNotifier.resolveTreeStageLabel(10, TransferState.PROGRESS, "  Menyiapkan unggahan  ")
        )
        assertEquals(
            "Biji",
            YggNotifier.resolveTreeStageLabel(10, TransferState.PROGRESS, "   ")
        )
        assertEquals(
            "Layu",
            YggNotifier.resolveTreeStageLabel(10, TransferState.FAILED, "Menyiapkan unggahan")
        )
    }

    @Test
    fun `resolvePercentLabel formats progress and terminal states`() {
        assertEquals("...", YggNotifier.resolvePercentLabel(-1, TransferState.PROGRESS))
        assertEquals("0%", YggNotifier.resolvePercentLabel(0, TransferState.PROGRESS))
        assertEquals("42%", YggNotifier.resolvePercentLabel(42, TransferState.PROGRESS))
        assertEquals("100%", YggNotifier.resolvePercentLabel(100, TransferState.PROGRESS))
        assertEquals("100%", YggNotifier.resolvePercentLabel(150, TransferState.PROGRESS))
        assertEquals("OK!", YggNotifier.resolvePercentLabel(0, TransferState.DONE))
        assertEquals("GAGAL", YggNotifier.resolvePercentLabel(42, TransferState.FAILED))
        assertEquals("BATAL", YggNotifier.resolvePercentLabel(42, TransferState.CANCELLED))
    }
}
