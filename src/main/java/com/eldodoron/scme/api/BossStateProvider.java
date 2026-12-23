package com.eldodoron.scme.api;

import net.minecraft.world.entity.LivingEntity;

/**
 * Custom quad-state boss lifecycle evaluator allowing boss mods to accurately distinguish
 * unawakened ({@link BossState#DORMANT}), fighting ({@link BossState#ACTIVE}), and
 * multi-second death-animation ({@link BossState#DEFEATED}) states.
 * <p>
 * Return {@link BossState#NOT_MATCHED} for entities this provider does not own.
 */
@FunctionalInterface
public interface BossStateProvider {
    BossState evaluate(LivingEntity entity, ArenaContext context);
}
