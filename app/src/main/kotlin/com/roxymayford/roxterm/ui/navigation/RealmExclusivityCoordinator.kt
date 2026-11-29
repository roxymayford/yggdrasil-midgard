package com.roxymayford.roxterm.ui.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Menandai dunia (*realm*) yang sedang aktif menggunakan sumber daya utama aplikasi.
 * Hanya satu dunia yang boleh aktif pada satu waktu untuk menjaga RAM di perangkat kelas menengah.
 */
enum class ActiveRealm {
    NONE,
    YGGDRASIL_SSH,
    MIDGARD_KERNEL
}

/**
 * Koordinator eksklusivitas tunggal antara dunia **Yggdrasil (SSH)** dan **Midgard (Kernel Python)**.
 * Saat salah satu dunia diaktifkan atau mulai menyala, dunia pasangannya otomatis dimatikan agar
 * tidak pernah berjalan bersamaan di latar belakang.
 */
class RealmExclusivityCoordinator(
    private val onShutdownMidgard: () -> Unit,
    private val onDisconnectSsh: () -> Unit
) {

    private val lock = Any()
    private val _activeRealm = MutableStateFlow(ActiveRealm.NONE)
    val activeRealm: StateFlow<ActiveRealm> = _activeRealm.asStateFlow()

    /**
     * Dipanggil saat pengguna memilih masuk ke dunia Yggdrasil (SSH) dari Bifröst Gate.
     */
    fun activateYggdrasil() {
        synchronized(lock) {
            _activeRealm.value = ActiveRealm.YGGDRASIL_SSH
        }
        onShutdownMidgard()
    }

    /**
     * Dipanggil saat pengguna memilih masuk ke dunia Midgard (Notebook Offline) dari Bifröst Gate.
     */
    fun activateMidgard() {
        synchronized(lock) {
            _activeRealm.value = ActiveRealm.MIDGARD_KERNEL
        }
        onDisconnectSsh()
    }

    /**
     * Dipanggil ketika state SSH bergerak aktif (`Connecting`, `Connected`, atau `Reconnecting`).
     */
    fun onSshBecomingActive() {
        val switched = synchronized(lock) {
            val prev = _activeRealm.value
            _activeRealm.value = ActiveRealm.YGGDRASIL_SSH
            prev != ActiveRealm.YGGDRASIL_SSH
        }
        if (switched) {
            onShutdownMidgard()
        }
    }

    /**
     * Dipanggil ketika proses kernel Python Midgard mulai mengikat atau memasuki status aktif.
     */
    fun onMidgardKernelBecomingActive() {
        val switched = synchronized(lock) {
            val prev = _activeRealm.value
            _activeRealm.value = ActiveRealm.MIDGARD_KERNEL
            prev != ActiveRealm.MIDGARD_KERNEL
        }
        if (switched) {
            onDisconnectSsh()
        }
    }

    /**
     * Menentukan apakah penjadwalan worker SSH di background diizinkan (ditahan saat di mode Midgard).
     */
    fun shouldScheduleSshBackgroundWork(): Boolean {
        return _activeRealm.value != ActiveRealm.MIDGARD_KERNEL
    }

    /**
     * Mengosongkan status dunia aktif saat ini.
     */
    fun clearActiveRealm() {
        synchronized(lock) {
            _activeRealm.value = ActiveRealm.NONE
        }
    }
}
