package com.eldodoron.scme.api;

/**
 * Quad-state boss combat lifecycle returned by {@link BossStateProvider}.
 */
public enum BossState {
    /**
     * This provider does not recognize or handle the entity; SCME should consult other
     * providers or fall back to built-in boss heuristics.
     */
    NOT_MATCHED,

    /**
     * Entity is a recognized boss, but is currently unawakened / sleeping / dormant.
     * Prevents false early arena locks in {@code BOSS_ONLY} mode.
     */
    DORMANT,

    /**
     * Entity is an active boss engaged in or ready for combat.
     */
    ACTIVE,

    /**
     * Entity has been defeated (including multi-second death animations before corpse removal).
     * Triggers immediate arena unlock with {@link ReleaseReason#BOSS_DEFEATED}.
     */
    DEFEATED
}
