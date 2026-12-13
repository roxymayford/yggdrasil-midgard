package com.roxymayford.roxterm.ui.world

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.domain.model.FishSpecies

/**
 * Satu ekor ikan hasil pancingan yang sedang diletakkan pemain di atas meja Tempat Makan NPC (`npc_dining`).
 */
@Immutable
data class PlacedDiningFish(
    val slotIndex: Int,
    val species: FishSpecies,
    val offsetX: Float,
    val bitesRemaining: Int,
    val maxBites: Int
)

/**
 * Kejadian satu gigitan hewan NPC saat menyantap ikan yang diletakkan pemain di Tempat Makan.
 */
data class DiningBiteEvent(
    val offsetX: Float,
    val species: FishSpecies,
    val finishedFish: Boolean
)

/**
 * Pengelola tumpukan ikan di Tempat Makan NPC (`npc_dining`) hingga 6 slot simultan.
 * Ketika pemain meletakkan ikan dari Inventory, seluruh hewan roaming Bumi bergegas datang
 * dan menyantap ikan tersebut sedikit demi sedikit hingga habis disertai partikel hati & remah.
 */
class DiningFeastController {

    private val slots = arrayOfNulls<PlacedDiningFish>(MAX_PLACED_FISH)
    private var biteAccumSec: Float = 0f
    private var roundRobinCursor: Int = 0

    /** Bernilai `true` apabila masih ada minimal 1 ikan di atas meja Tempat Makan. */
    val hasFish: Boolean
        get() {
            for (i in slots.indices) {
                if (slots[i] != null) return true
            }
            return false
        }

    /** Jumlah total ekor ikan yang saat ini berada di atas meja Tempat Makan (`0..6`). */
    val fishCount: Int
        get() {
            var count = 0
            for (i in slots.indices) {
                if (slots[i] != null) count++
            }
            return count
        }

    /** Mengembalikan salinan daftar ikan di meja makan untuk dirender di Canvas tanpa null. */
    fun activeFishCount(): Int = fishCount

    /** Mengakses slot meja makan ke-[index] secara langsung tanpa alokasi daftar baru pada 60 Hz. */
    fun fishAtSlot(index: Int): PlacedDiningFish? =
        if (index in slots.indices) slots[index] else null

    /** Menaruh 1 ekor [species] ke slot kosong pertama di Tempat Makan; `false` bila meja penuh (`6` ikan). */
    fun placeFish(species: FishSpecies): Boolean {
        for (i in slots.indices) {
            if (slots[i] == null) {
                val bites = species.bitesToConsume.coerceAtLeast(1)
                slots[i] = PlacedDiningFish(
                    slotIndex = i,
                    species = species,
                    offsetX = SLOT_OFFSETS_X[i],
                    bitesRemaining = bites,
                    maxBites = bites
                )
                return true
            }
        }
        return false
    }

    /**
     * Memajukan timer santap makan berdasarkan jumlah hewan NPC yang sudah duduk makan di meja
     * ([settledEaterCount]). Mengembalikan [DiningBiteEvent] tiap kali 1 gigitan ikan dimakan.
     */
    fun step(dtSec: Float, settledEaterCount: Int): DiningBiteEvent? {
        if (dtSec <= 0f || !hasFish || settledEaterCount <= 0) {
            if (!hasFish) {
                biteAccumSec = 0f
            }
            return null
        }

        // Semakin banyak pet yang berkumpul makan, semakin ramai & cepat ikan disantap (dibatasi aman).
        val speedScale = (1f + (settledEaterCount - 1) * 0.22f).coerceIn(1f, 2.0f)
        biteAccumSec += dtSec * speedScale
        if (biteAccumSec < BASE_BITE_INTERVAL_SEC) {
            return null
        }
        biteAccumSec -= BASE_BITE_INTERVAL_SEC

        for (step in slots.indices) {
            val idx = (roundRobinCursor + step) % slots.size
            val fish = slots[idx] ?: continue
            roundRobinCursor = (idx + 1) % slots.size
            val nextBites = fish.bitesRemaining - 1
            return if (nextBites <= 0) {
                slots[idx] = null
                DiningBiteEvent(
                    offsetX = fish.offsetX,
                    species = fish.species,
                    finishedFish = true
                )
            } else {
                slots[idx] = fish.copy(bitesRemaining = nextBites)
                DiningBiteEvent(
                    offsetX = fish.offsetX,
                    species = fish.species,
                    finishedFish = false
                )
            }
        }
        return null
    }

    /** Mengosongkan seluruh ikan di meja makan. */
    fun clear() {
        for (i in slots.indices) {
            slots[i] = null
        }
        biteAccumSec = 0f
        roundRobinCursor = 0
    }

    companion object {
        const val MAX_PLACED_FISH: Int = 6
        const val BASE_BITE_INTERVAL_SEC: Float = 1.65f
        private val SLOT_OFFSETS_X = floatArrayOf(-48f, -29f, -10f, 10f, 29f, 48f)
    }
}
