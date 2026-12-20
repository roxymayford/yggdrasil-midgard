package com.roxymayford.roxterm.ui.world.input

import androidx.compose.runtime.Immutable

/**
 * Daftar aksi bernama yang dipisahkan dari perangkat masukan (sentuh multitouch atau keyboard fisik).
 */
enum class GameAction {
    MOVE_LEFT,
    MOVE_RIGHT,
    MOVE_DOWN,
    JUMP,
    ACTION
}

/**
 * Snapshot masukan terpisah antara status ditahan (*held*) dan pemicu tepi (*edge pressed*)
 * untuk satu tick fisika platformer `60 Hz`.
 */
@Immutable
data class InputState(
    val left: Boolean = false,
    val right: Boolean = false,
    val down: Boolean = false,
    val jumpPressed: Boolean = false,
    val jumpHeld: Boolean = false,
    val actionPressed: Boolean = false
) {
    /** Apakah ada input arah atau lompat yang sedang aktif dari pemain. */
    val isAnyInputActive: Boolean
        get() = left || right || down || jumpPressed || jumpHeld || actionPressed

    companion object {
        val IDLE = InputState()
    }
}

/**
 * Penampung thread-safe ringan untuk menjembatani event sentuh/keyboard UI ke loop fixed-timestep `60 Hz`
 * tanpa kehilangan ketukan cepat (*fast tap*) di antara dua tick fisika.
 */
class PlatformerInputController {
    @Volatile
    var leftHeld: Boolean = false
        private set

    @Volatile
    var rightHeld: Boolean = false
        private set

    @Volatile
    var downHeld: Boolean = false
        private set

    @Volatile
    var jumpHeld: Boolean = false
        private set

    @Volatile
    var actionHeld: Boolean = false
        private set

    private var latchedJumpPress: Boolean = false
    private var latchedActionPress: Boolean = false
    private val lock = Any()

    /**
     * Memperbarui status aksi [action] dan mengunci event *edge press* bila transisi `false -> true`.
     */
    fun setActionHeld(action: GameAction, held: Boolean) {
        synchronized(lock) {
            when (action) {
                GameAction.MOVE_LEFT -> leftHeld = held
                GameAction.MOVE_RIGHT -> rightHeld = held
                GameAction.MOVE_DOWN -> downHeld = held
                GameAction.JUMP -> {
                    if (held && !jumpHeld) {
                        latchedJumpPress = true
                    }
                    jumpHeld = held
                }
                GameAction.ACTION -> {
                    if (held && !actionHeld) {
                        latchedActionPress = true
                    }
                    actionHeld = held
                }
            }
        }
    }

    /**
     * Memicu satu event *edge press* eksplisit untuk aksi diskrit (`JUMP` atau `ACTION`).
     */
    fun triggerEdge(action: GameAction) {
        synchronized(lock) {
            when (action) {
                GameAction.JUMP -> latchedJumpPress = true
                GameAction.ACTION -> latchedActionPress = true
                else -> Unit
            }
        }
    }

    /**
     * Mengambil snapshot [InputState] untuk satu tick fisika dan mengonsumsi latch *edge press*.
     */
    fun consumePhysicsTickInput(): InputState {
        synchronized(lock) {
            val state = InputState(
                left = leftHeld,
                right = rightHeld,
                down = downHeld,
                jumpPressed = latchedJumpPress,
                jumpHeld = jumpHeld,
                actionPressed = latchedActionPress
            )
            latchedJumpPress = false
            latchedActionPress = false
            return state
        }
    }

    /**
     * Mengambil & mengonsumsi apakah aksi `ACTION` (`ACT`) ditekan sejak pembacaan terakhir.
     */
    fun consumeActionPressed(): Boolean {
        synchronized(lock) {
            val pressed = latchedActionPress
            latchedActionPress = false
            return pressed
        }
    }

    /**
     * Memeriksa apakah pengguna sedang menekan tombol gerak atau lompat tanpa mengonsumsi edge latch.
     */
    fun hasActiveMovementInput(): Boolean =
        leftHeld || rightHeld || downHeld || jumpHeld || latchedJumpPress

    /**
     * Mengosongkan seluruh status input (misalnya saat aplikasi masuk latar belakang `ON_STOP`).
     */
    fun clearAll() {
        synchronized(lock) {
            leftHeld = false
            rightHeld = false
            downHeld = false
            jumpHeld = false
            actionHeld = false
            latchedJumpPress = false
            latchedActionPress = false
        }
    }
}
