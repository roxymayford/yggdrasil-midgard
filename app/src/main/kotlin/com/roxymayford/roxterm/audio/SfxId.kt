package com.roxymayford.roxterm.audio

import com.roxymayford.roxterm.R

/**
 * Katalog efek suara chiptune deterministik RoxTerm (`res/raw/sfx_*.wav`)
 * beserta pengali volume bawaan per aset dan batas jeda (*cooldown*) anti-spam.
 */
enum class SfxId(
    val resId: Int,
    val baseVolume: Float,
    val cooldownMs: Long
) {
    JUMP(R.raw.sfx_jump, 0.80f, 0L),
    LAND(R.raw.sfx_land, 0.80f, 80L),
    STEP_A(R.raw.sfx_step_a, 0.35f, 0L),
    STEP_B(R.raw.sfx_step_b, 0.35f, 0L),
    PROXIMITY(R.raw.sfx_proximity, 0.65f, 220L),
    INTERACT(R.raw.sfx_interact, 0.80f, 120L),
    DOOR_ENTER(R.raw.sfx_door_enter, 0.90f, 500L),
    ALERT_APPROVAL(R.raw.sfx_alert_approval, 1.00f, 5_000L),
    ALERT_ERROR(R.raw.sfx_alert_error, 1.00f, 5_000L),
    AGENT_DONE(R.raw.sfx_agent_done, 0.85f, 3_000L),
    PANEL_OPEN(R.raw.sfx_panel_open, 0.70f, 100L),
    PANEL_CLOSE(R.raw.sfx_panel_close, 0.65f, 100L),
    SEND(R.raw.sfx_send, 0.85f, 150L),
    TOGGLE_ON(R.raw.sfx_toggle_on, 0.75f, 60L),
    TOGGLE_OFF(R.raw.sfx_toggle_off, 0.75f, 60L),
    KEY_TICK(R.raw.sfx_key_tick, 0.55f, 30L),
    CONNECTED(R.raw.sfx_connected, 0.85f, 2_000L),
    RECONNECTING(R.raw.sfx_reconnecting, 0.80f, 5_000L),
    DISCONNECTED(R.raw.sfx_disconnected, 0.85f, 2_000L)
}
