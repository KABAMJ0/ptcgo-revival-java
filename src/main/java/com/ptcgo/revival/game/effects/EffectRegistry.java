package com.ptcgo.revival.game.effects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Where card effects plug into the engine, keyed by card guid (Trainers) or by the abilityID the client shows in
 * PIE_ABILITIES (attacks and abilities). The engine never branches on a card: it asks the registry. An empty
 * registry reproduces the Python `unimplemented` behaviour:
 * <ul>
 *   <li>attacks deal their printed damage only;</li>
 *   <li>Trainers/Supporters/Stadiums/Tools are playable and do nothing (the card is discarded, a Stadium stays);</li>
 *   <li>Abilities with no registered effect are not offered at all.</li>
 * </ul>
 */
public final class EffectRegistry {
    public enum Activation { ONCE_PER_TURN, UNLIMITED }

    /** Attack behaviour. A null effect = printed damage only. */
    public record AttackSpec(AttackEffect effect, PlayCondition condition, boolean usableFirstTurn,
                             boolean usableDespiteConditions, boolean usableFromBench) {
        public static AttackSpec of(AttackEffect e) {
            return new AttackSpec(e, null, false, false, false);
        }
    }

    /** Trainer behaviour; {@code playCost} = other hand cards discarded as a play cost. */
    public record TrainerSpec(TrainerEffect effect, PlayCondition condition, TargetProvider targets, int playCost) {
        public static TrainerSpec of(TrainerEffect e) {
            return new TrainerSpec(e, null, null, 0);
        }
    }

    public record AbilitySpec(AbilityEffect effect, PlayCondition condition, Activation activation, boolean endsTurn,
                              boolean vstar) {
        public static AbilitySpec of(AbilityEffect e) {
            return new AbilitySpec(e, null, Activation.ONCE_PER_TURN, false, false);
        }
    }

    /**
     * An attack a Pokemon Tool grants its holder (Python {@code granted_abilities} on a PokemonToolCardDef): the PIE row
     * the client shows, which holders may use it, and the behaviour.
     */
    public record GrantedAttack(String rowJson, java.util.function.Predicate<com.ptcgo.revival.game.model.CardEntity> holderCondition,
                                AttackSpec spec) {
        public com.fasterxml.jackson.databind.JsonNode row() {
            try {
                return new com.fasterxml.jackson.databind.ObjectMapper().readTree(rowJson);
            } catch (java.io.IOException e) {
                throw new IllegalStateException("bad granted attack row", e);
            }
        }

        public String abilityId() {
            return row().path("abilityID").asText();
        }
    }

    private final Map<String, AttackSpec> attacks = new HashMap<>();
    private final Map<String, List<GrantedAttack>> grantedByTool = new HashMap<>();
    private final java.util.Set<String> grantedIds = new java.util.HashSet<>();
    private final Map<String, TrainerSpec> trainers = new HashMap<>();
    private final Map<String, AbilitySpec> abilities = new HashMap<>();
    private final List<DamageModifier> damageModifiers = new CopyOnWriteArrayList<>();

    /** The registry with nothing registered (printed damage only). */
    public static EffectRegistry empty() {
        return new EffectRegistry();
    }

    public EffectRegistry attack(String abilityId, AttackSpec spec) {
        attacks.put(abilityId.toLowerCase(Locale.ROOT), spec);
        return this;
    }

    /** Registers a tool-granted attack: offered only while the holder passes the condition. */
    public EffectRegistry grantedAttack(String toolGuid, GrantedAttack granted) {
        grantedByTool.computeIfAbsent(toolGuid.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(granted);
        String id = granted.abilityId().toLowerCase(Locale.ROOT);
        grantedIds.add(id);
        AttackSpec s = granted.spec();
        PlayCondition holderOk = (board, turn, playerId, card) -> granted.holderCondition().test(card)
                && (s.condition() == null || s.condition().test(board, turn, playerId, card));
        attacks.put(id, new AttackSpec(s.effect(), holderOk, s.usableFirstTurn(), s.usableDespiteConditions(), s.usableFromBench()));
        return this;
    }

    /** The attacks a tool grants (empty when none). */
    public List<GrantedAttack> grantedBy(String toolGuid) {
        return toolGuid == null ? List.of() : grantedByTool.getOrDefault(toolGuid.toLowerCase(Locale.ROOT), List.of());
    }

    public boolean isGrantedAttackId(String abilityId) {
        return abilityId != null && grantedIds.contains(abilityId.toLowerCase(Locale.ROOT));
    }

    public EffectRegistry trainer(String cardGuid, TrainerSpec spec) {
        trainers.put(cardGuid.toLowerCase(Locale.ROOT), spec);
        return this;
    }

    public EffectRegistry ability(String abilityId, AbilitySpec spec) {
        abilities.put(abilityId.toLowerCase(Locale.ROOT), spec);
        return this;
    }

    public EffectRegistry damageModifier(DamageModifier m) {
        damageModifiers.add(m);
        return this;
    }

    public AttackSpec attack(String abilityId) {
        return abilityId == null ? null : attacks.get(abilityId.toLowerCase(Locale.ROOT));
    }

    public TrainerSpec trainer(String cardGuid) {
        return cardGuid == null ? null : trainers.get(cardGuid.toLowerCase(Locale.ROOT));
    }

    public AbilitySpec ability(String abilityId) {
        return abilityId == null ? null : abilities.get(abilityId.toLowerCase(Locale.ROOT));
    }

    /** Every registered attack id (lower case); read-only, for collision checks. */
    public java.util.Set<String> attackIds() {
        return java.util.Collections.unmodifiableSet(attacks.keySet());
    }

    public List<DamageModifier> damageModifiers() {
        return new ArrayList<>(damageModifiers);
    }
}
