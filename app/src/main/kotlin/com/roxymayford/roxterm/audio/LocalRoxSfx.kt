package com.roxymayford.roxterm.audio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Saluran komposisi terpusat untuk memicu efek suara UI di seluruh pohon Compose
 * sambil tetap ramah `@Preview` (default no-op).
 */
val LocalRoxSfx = staticCompositionLocalOf<(SfxId) -> Unit> { {} }

/**
 * Pegangan siklus hidup suara panel agar komponen yang berpindah langsung ke dialog lain
 * atau terminal dapat menekan suara tutup (`PANEL_CLOSE`) secara sinkron sebelum disposisi.
 */
@Stable
class PanelSfxHandle {
    var suppressNextClose: Boolean = false
}

/**
 * Memutar [SfxId.PANEL_OPEN] ketika panel memasuki komposisi dan [SfxId.PANEL_CLOSE] saat keluar,
 * kecuali [PanelSfxHandle.suppressNextClose] disetel sebelum disposisi.
 */
@Composable
fun rememberPanelSfxHandle(): PanelSfxHandle {
    val playSfx = LocalRoxSfx.current
    val handle = remember { PanelSfxHandle() }
    DisposableEffect(playSfx, handle) {
        playSfx(SfxId.PANEL_OPEN)
        onDispose {
            if (!handle.suppressNextClose) {
                playSfx(SfxId.PANEL_CLOSE)
            }
        }
    }
    return handle
}

/**
 * Efek komposisi sederhana untuk dialog standar yang memutar [SfxId.PANEL_OPEN] saat tampil
 * dan [SfxId.PANEL_CLOSE] saat ditutup.
 */
@Composable
fun PanelSfxEffect() {
    rememberPanelSfxHandle()
}
