package com.ptcgo.revival.game.effects;

import com.ptcgo.revival.game.model.Board;
import com.ptcgo.revival.game.model.CardEntity;

import java.util.List;
import java.util.random.RandomGenerator;

/** What an {@link EffectContext} may ask of the running match (implemented by the engine's GameSession). */
public interface SessionOps {
    String gameId();

    Board board();

    TurnStateView turn();

    RandomGenerator rng();

    EffectRegistry registry();

    ConditionState conditions();

    void statAdd(String playerId, String key, int amount);

    void statMax(String playerId, String key, int value);

    void creditCardDamage(String playerId, CardEntity attacker, int amount);

    void recordDamage(String targetId, int dealt, boolean byAttack);

    void markHealed(String entityId);

    /** Lets {@code playerId} pick up to {@code count} (at least {@code minimum}) of the candidates. */
    List<CardEntity> pickEntities(String playerId, String sourceId, List<CardEntity> candidates, int count,
                                  int minimum, String prompt);

    /**
     * Full-screen card browser (Python {@code prompt_card_chooser}): the player picks up to {@code count} of
     * {@code cards} (at least {@code minimum}, clamped to how many exist); faces ride the offer, so hidden-zone cards
     * need no prior introduction. Returns the picked cards in pick order.
     */
    default List<CardEntity> pickCards(String playerId, String sourceId, List<CardEntity> cards, int count, int minimum,
                                       String prompt) {
        throw new UnsupportedOperationException("pickCards is not supported by this SessionOps");
    }

    /** Maximum HP after any modifiers (the printed max by default). */
    int maxHp(CardEntity pokemon);

    /**
     * "The Defending Pokemon can't retreat during your opponent's next turn" (Python {@code ctx.lock_retreat}). The
     * engine clears the lock when the Pokemon leaves the Active spot.
     */
    default void lockRetreat(CardEntity target) {
        throw new UnsupportedOperationException("lockRetreat is not supported by this SessionOps");
    }

    // ---- engine services used by the richer attack effects (the SWSH7 batch). Test stubs may leave them unsupported.

    /** The full turn state (locks, ledgers, temporary passives). */
    default com.ptcgo.revival.game.engine.TurnState turnState() {
        throw new UnsupportedOperationException("turnState is not supported by this SessionOps");
    }

    /** Damage modifiers in force: the registry's plus live temporary passives. */
    default List<DamageModifier> damageModifiers() {
        return registry().damageModifiers();
    }

    /** Button dialog (Python {@code prompt_player_choice}); returns the picked index. */
    default int promptChoice(String playerId, String prompt, List<String> buttons) {
        return 0;
    }

    /**
     * Card browser showing {@code display} (a superset of {@code cards}) with only {@code cards} selectable (Python
     * {@code prompt_card_chooser(display_cards=...)}).
     */
    default List<CardEntity> pickCards(String playerId, String sourceId, List<CardEntity> cards, List<CardEntity> display,
                                       int count, int minimum, String prompt) {
        return pickCards(playerId, sourceId, cards, count, minimum, prompt);
    }

    /** The player who took the first turn. */
    default String firstPlayerId() {
        return board().firstPlayerId;
    }

    /** Clears every effect that ends when a Pokemon leaves the Active spot or play (Python clear_pokemon_effects). */
    default void clearPokemonState(CardEntity pokemon) {
        conditions().clear(pokemon.entityId);
        pokemon.setConditions(List.of());
    }

    /** Bench capacity for a player. */
    default int benchCapacity(String playerId) {
        return 5;
    }
}
