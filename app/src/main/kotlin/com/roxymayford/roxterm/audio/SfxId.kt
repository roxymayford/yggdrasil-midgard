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
    DISCONNECTED(R.raw.sfx_disconnected, 0.85f, 2_000L),
    BOSS_EMERGE(R.raw.sfx_boss_emerge, 1.00f, 900L),
    BOSS_SAGA_ROAR(R.raw.sfx_boss_saga_roar, 1.00f, 950L),
    BOSS_BITE(R.raw.sfx_boss_bite, 1.00f, 450L),
    BOSS_SPLASH(R.raw.sfx_boss_splash, 1.00f, 550L),
    BOSS_SURGE(R.raw.sfx_boss_surge, 1.00f, 650L),
    BOSS_CATCH(R.raw.sfx_boss_catch, 1.00f, 800L),
    GOD_CHIME(R.raw.sfx_god_chime, 1.00f, 450L),
    HELL_SWORD_SLASH(R.raw.sfx_hell_sword_slash, 0.90f, 70L),
    HELL_SHADOW_SLASH(R.raw.sfx_hell_shadow_slash, 0.90f, 70L),
    HELL_CRIT_HIT(R.raw.sfx_hell_crit_hit, 0.95f, 80L),
    HELL_DASH(R.raw.sfx_hell_dash, 0.85f, 120L),
    HELL_FLAME_SKILL(R.raw.sfx_hell_flame_skill, 0.95f, 220L),
    HELL_VOID_SKILL(R.raw.sfx_hell_void_skill, 0.95f, 220L),
    HELL_ULT_IMPACT(R.raw.sfx_hell_ult_impact, 1.00f, 400L),
    HELL_MORPH(R.raw.sfx_hell_morph, 0.95f, 350L),
    HELL_BOSS_SLAM(R.raw.sfx_hell_boss_slam, 1.00f, 260L),
    HELL_HERO_HURT(R.raw.sfx_hell_hero_hurt, 0.95f, 180L),
    HELL_MAGIC_SPELL(R.raw.sfx_hell_magic_spell, 0.95f, 240L),
    HELL_BUFF(R.raw.sfx_hell_buff, 0.90f, 180L),
    HELL_DEBUFF(R.raw.sfx_hell_debuff, 0.90f, 180L),
    HELL_ENERGY_SURGE(R.raw.sfx_hell_energy_surge, 1.00f, 350L);

    /** Durasi auto-ducking BGM Boss (ms) agar auman, gigitan, dan cipratan Boss tidak pernah kalah suara. */
    val bossDuckDurationMs: Long
        get() = when (this) {
            BOSS_SAGA_ROAR -> 2_600L
            BOSS_EMERGE -> 2_300L
            BOSS_SURGE -> 1_400L
            BOSS_SPLASH -> 1_100L
            BOSS_BITE -> 900L
            BOSS_CATCH -> 1_800L
            HELL_ULT_IMPACT -> 1_100L
            HELL_BOSS_SLAM -> 950L
            HELL_ENERGY_SURGE -> 700L
            else -> 0L
        }
}
