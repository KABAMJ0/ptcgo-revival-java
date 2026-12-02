package com.ptcgo.revival.game.effects;

import com.ptcgo.revival.game.model.CardEntity;

import java.util.function.Predicate;

/**
 * The temporary passives attack effects install (Python {@code passives_common.py}: TempShieldPassive,
 * AttackDebuffPassive, SelfAttackCostRaisePassive, SelfRetreatCostRaisePassive) plus the card-specific ones of the
 * SWSH7 batch.
 */
public final class Passives {
    private Passives() {}

    /**
     * Python {@code TempShieldPassive}: reduce-N / prevent / effects_too shield on its carrier versus opposing attacks;
     * {@code attackerPred} narrows which attackers it answers.
     */
    public record Shield(Integer reduce, boolean prevent, boolean effectsToo, Predicate<CardEntity> attackerPred)
            implements TempPassive {
        public static Shield reduce(int n) {
            return new Shield(n, false, false, null);
        }

        public static Shield prevent(boolean effectsToo) {
            return new Shield(null, true, effectsToo, null);
        }

        private boolean answers(DamageCalc calc, CardEntity carrier) {
            if (!(calc.isAttack && calc.isOpposing())) return false;
            if (calc.target != carrier) return false;
            return attackerPred == null || attackerPred.test(calc.attacker);
        }

        @Override
        public void modifyTaken(DamageCalc calc, CardEntity carrier) {
            if (reduce != null && reduce > 0 && answers(calc, carrier)) calc.amount = Math.max(0, calc.amount - reduce);
        }

        @Override
        public boolean prevents(DamageCalc calc, CardEntity carrier) {
            return prevent && answers(calc, carrier);
        }

        @Override
        public boolean blocksAttackEffects(CardEntity target, CardEntity carrier, CardEntity attacker) {
            if (!effectsToo || carrier != target) return false;
            return attackerPred == null || (attacker != null && attackerPred.test(attacker));
        }
    }

    /** Python {@code AttackDebuffPassive}: the carrier's attacks do N less (dealt side, before W/R). */
    public record AttackDebuff(int amount) implements TempPassive {
        @Override
        public void modifyDealt(DamageCalc calc, CardEntity carrier) {
            if (calc.isAttack && calc.isOpposing() && calc.attacker == carrier) calc.amount -= amount;
        }
    }

    /** Python {@code SelfAttackCostRaisePassive}: the carrier's attacks cost [C] N more. */
    public record AttackCostRaise(int extra) implements TempPassive {
        @Override
        public int extraAttackCost(CardEntity pokemon, CardEntity carrier) {
            return pokemon == carrier ? extra : 0;
        }
    }

    /** Python {@code SelfRetreatCostRaisePassive}: the carrier's Retreat Cost is [C] N more. */
    public record RetreatCostRaise(int extra) implements TempPassive {
        @Override
        public int extraRetreatCost(CardEntity pokemon, CardEntity carrier) {
            return pokemon == carrier ? extra : 0;
        }
    }

    /** Eiscue's Blockface: prevent all damage done to the carrier by attacks from Basic Pokemon. */
    public record PreventFromBasic() implements TempPassive {
        @Override
        public boolean prevents(DamageCalc calc, CardEntity carrier) {
            return calc.isAttack && calc.isOpposing() && calc.target == carrier && calc.attacker != null
                    && calc.attacker.stage() == 0;
        }
    }

    /** Marshadow's Shadow Flicker: one more Prize card when the carrier is Knocked Out. */
    public record ExtraPrize(int count) implements TempPassive {
        @Override
        public int extraPrizes(CardEntity knockedOut, CardEntity carrier) {
            return knockedOut == carrier ? count : 0;
        }
    }
}
