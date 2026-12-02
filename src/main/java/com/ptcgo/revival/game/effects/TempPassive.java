package com.ptcgo.revival.game.effects;

import com.ptcgo.revival.game.model.CardEntity;

/**
 * An effect-granted passive bound to one Pokemon (its carrier) for a limited time: Python's {@code TempPassive}
 * (board.temporary_passives) carrying a {@code Passive}. Every hook receives the carrier so one instance can be
 * reused. The engine drops the passive when its lifetime ends or the carrier leaves the Active spot / play.
 */
public interface TempPassive {
    /** Attacker-side damage rewrite, before Weakness/Resistance (Python {@code modify_damage_dealt}). */
    default void modifyDealt(DamageCalc calc, CardEntity carrier) {}

    /** Defender-side damage rewrite, after Weakness/Resistance (Python {@code modify_damage_taken}). */
    default void modifyTaken(DamageCalc calc, CardEntity carrier) {}

    /** Python {@code prevents_damage}. */
    default boolean prevents(DamageCalc calc, CardEntity carrier) {
        return false;
    }

    /** Python {@code blocks_attack_effects}: shields {@code target} from opposing attack effects. */
    default boolean blocksAttackEffects(CardEntity target, CardEntity carrier, CardEntity attacker) {
        return false;
    }

    /** Extra [C] added to {@code pokemon}'s attack costs (Python {@code modify_attack_cost}). */
    default int extraAttackCost(CardEntity pokemon, CardEntity carrier) {
        return 0;
    }

    /** Extra [C] added to {@code pokemon}'s retreat cost (Python {@code modify_retreat_cost}). */
    default int extraRetreatCost(CardEntity pokemon, CardEntity carrier) {
        return 0;
    }

    /** Prize cards added when {@code knockedOut} is Knocked Out (Python {@code modify_prizes_for_knockout}). */
    default int extraPrizes(CardEntity knockedOut, CardEntity carrier) {
        return 0;
    }

    /** Adapts the live installed passives to {@link DamageModifier}s bound to their carriers. */
    static java.util.List<DamageModifier> modifiers(java.util.List<Installed> live,
            java.util.function.Function<String, CardEntity> cardById) {
        java.util.List<DamageModifier> out = new java.util.ArrayList<>();
        for (Installed installed : live) {
            CardEntity carrier = cardById.apply(installed.carrierId());
            if (carrier == null) continue;
            TempPassive passive = installed.passive();
            out.add(new DamageModifier() {
                @Override public void modifyDealt(DamageCalc calc) { passive.modifyDealt(calc, carrier); }
                @Override public void modifyTaken(DamageCalc calc) { passive.modifyTaken(calc, carrier); }
                @Override public boolean prevents(DamageCalc calc) { return passive.prevents(calc, carrier); }
            });
        }
        return out;
    }

    /** One installed passive: its carrier and the last turn it is active ({@code expiresAfterTurn}). */
    record Installed(TempPassive passive, String carrierId, int expiresAfterTurn, boolean fromAttack) {}
}
