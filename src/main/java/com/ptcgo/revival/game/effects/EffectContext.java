package com.ptcgo.revival.game.effects;

import com.ptcgo.revival.game.model.Board;
import com.ptcgo.revival.game.model.CardEntity;
import com.ptcgo.revival.game.wire.Attr;
import com.ptcgo.revival.game.wire.GameSequence;
import com.ptcgo.revival.game.wire.Msgs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What a card effect sees and may do. Messages an effect produces are queued here and flushed by the engine as
 * per-viewer brackets after the effect returns (attack effects ride inside the Attack bracket; tagged runs flush as
 * their own top-level brackets after it). The primitives mirror the ones the engine itself uses: damage with the
 * full weakness/resistance pipeline, coin flips, status conditions, healing, drawing and targeted selections.
 */
public final class EffectContext {
    /** One queued message: viewer null = everyone; bracket null = the default of the flush. */
    public record Queued(String viewerId, Object msg, String bracket) {}

    public final SessionOps ops;
    public final String playerId;
    /** The acting card: the attacking/ability Pokemon or the played Trainer. */
    public final CardEntity source;
    public final String abilityId;
    public final String title;
    /** Printed damage of the attack (0 for non-attacks). */
    public final int printedDamage;
    public final boolean attack;

    private final List<Queued> messages = new ArrayList<>();
    public final List<CardEntity> knockouts = new ArrayList<>();
    public final List<String> visualTargets = new ArrayList<>();
    public boolean dealtDamage;
    public boolean dealtOpponentDamage;
    public boolean endsTurn;
    public boolean attackKeepsTurn;
    public final List<Boolean> coinResults = new ArrayList<>();
    /** Free-form data for multi-step effects. */
    public final Map<String, Object> scratch = new java.util.LinkedHashMap<>();

    public EffectContext(SessionOps ops, String playerId, CardEntity source, String abilityId, String title,
                         int printedDamage, boolean attack) {
        this.ops = ops;
        this.playerId = playerId;
        this.source = source;
        this.abilityId = abilityId;
        this.title = title;
        this.printedDamage = printedDamage;
        this.attack = attack;
    }

    public Board board() {
        return ops.board();
    }

    public String opponentId() {
        return board().opponentOf(playerId);
    }

    public CardEntity myActive() {
        return board().activePokemon(playerId);
    }

    public CardEntity defender() {
        return board().activePokemon(opponentId());
    }

    public List<Queued> messages() {
        return messages;
    }

    public void queue(Map<String, Object> msg) {
        messages.add(new Queued(null, msg, null));
    }

    /** Queues a game message or a {@link Msgs.NestedSequence}; bracket null = the flush default. */
    public void queue(Object msg, String viewerId, GameSequence bracket) {
        messages.add(new Queued(viewerId, msg, bracket == null ? null : bracket.wire()));
    }

    /** The viewer's messages grouped into consecutive same-bracket runs. */
    public List<Map.Entry<String, List<Object>>> bracketRunsFor(String viewerId, String defaultBracket) {
        List<Map.Entry<String, List<Object>>> runs = new ArrayList<>();
        for (Queued q : messages) {
            if (q.viewerId() != null && !q.viewerId().equals(viewerId)) continue;
            String name = q.bracket() == null ? defaultBracket : q.bracket();
            if (!runs.isEmpty() && runs.get(runs.size() - 1).getKey().equals(name)) {
                runs.get(runs.size() - 1).getValue().add(q.msg());
            } else {
                List<Object> l = new ArrayList<>();
                l.add(q.msg());
                runs.add(Map.entry(name, l));
            }
        }
        return runs;
    }

    // ---- primitives ----------------------------------------------------------------------------

    /** Deals the attack's printed damage to the opposing Active. */
    public int dealDamage() {
        return dealDamage(printedDamage, null, false);
    }

    /**
     * Damages a Pokemon (default: the opposing Active) and returns the final amount after modifiers. Weakness and
     * resistance apply only to the opposing Active. {@code asCounters} places raw counters (no weakness/resistance,
     * no modifiers) with the counter-drop animation instead of the attack lunge.
     */
    public int dealDamage(int amount, CardEntity target, boolean asCounters) {
        return dealDamage(amount, target, asCounters, DamageCalc.Options.NONE);
    }

    /** {@link #dealDamage(int, CardEntity, boolean)} with Python's ignore_* keywords. */
    public int dealDamage(int amount, CardEntity target, boolean asCounters, DamageCalc.Options options) {
        CardEntity t = target != null ? target : defender();
        if (t == null || amount <= 0) return 0;
        boolean applyWr = t == defender();
        int dealt;
        DamageCalc calc = null;
        if (asCounters) {
            dealt = amount;
        } else {
            calc = DamageCalc.compute(board(), source, t, amount, attack, applyWr, title, ops.damageModifiers(), options);
            if (calc.prevented) return 0;
            dealt = calc.amount;
        }
        int current = t.hp();
        int remaining = Math.max(0, current - dealt);
        t.set(Attr.HP, remaining);
        String gid = ops.gameId();
        if (asCounters) {
            queue(Msgs.placeDamageEffect(gid, t.entityId, dealt));
            if (!visualTargets.contains(t.entityId)) visualTargets.add(t.entityId);
        } else {
            if (dealt > 0) dealtDamage = true;
            List<Integer> types = source.intList(Attr.POKEMON_TYPES);
            String typeName = types.isEmpty() ? "Colorless" : Attr.TYPE_NAMES.getOrDefault(types.get(0), "Colorless");
            queue(Msgs.cakeAttackEffect(gid, source.entityId, t.entityId, calc.weaknessHit, calc.resistanceHit, typeName,
                    title == null ? "" : title, dealt));
        }
        if (!java.util.Objects.equals(t.owningPlayerId, source.owningPlayerId)) {
            if (!asCounters) dealtOpponentDamage = true;
            if (dealt > 0) ops.recordDamage(t.entityId, dealt, attack && !asCounters);
            ops.statAdd(playerId, "damagedealt", dealt);
            ops.creditCardDamage(playerId, source, dealt);
            if (attack && !asCounters) ops.statMax(playerId, "biggestattack", dealt);
        }
        queueHpUpdate(t);
        if (remaining <= 0 && !knockouts.contains(t)) knockouts.add(t);
        return dealt;
    }

    private void queueHpUpdate(CardEntity t) {
        queue(Msgs.hpAttribute(ops.gameId(), t, ops.maxHp(t)));
    }

    /** Knocks a Pokemon Out directly (an effect, not damage). */
    public boolean knockOut(CardEntity target) {
        if (target == null) return false;
        target.set(Attr.HP, 0);
        queueHpUpdate(target);
        if (!knockouts.contains(target)) knockouts.add(target);
        return true;
    }

    /** Heals up to {@code amount} damage from a Pokemon (default: own Active); returns the healed amount. */
    public int heal(int amount, CardEntity target) {
        CardEntity t = target != null ? target : myActive();
        if (t == null || amount <= 0) return 0;
        int current = t.hp();
        int healed = Math.min(ops.maxHp(t), current + amount) - current;
        if (healed <= 0) return 0;
        t.set(Attr.HP, current + healed);
        ops.markHealed(t.entityId);
        ops.statAdd(playerId, "damagehealed", healed);
        String gid = ops.gameId();
        queue(Msgs.creatureHeal(gid, source.entityId, List.of(t.entityId), healed));
        queue(Msgs.creatureHeal(gid, source.entityId, List.of(), 0)); // trailing empty event: fire-and-forget path
        queueHpUpdate(t);
        return healed;
    }

    /** Flips coins for an effect; results are true = heads. One MultipleCoinFlipWithContextEffect shows the run. */
    public List<Boolean> flipCoins(int count, String flipTitle) {
        List<Boolean> out = new ArrayList<>();
        if (count <= 0) return out;
        List<Integer> wire = new ArrayList<>();
        for (int i = 0; i < count; i++) wire.add(ops.rng().nextBoolean() ? 0 : 1);
        int heads = (int) wire.stream().filter(r -> r == 0).count();
        ops.statAdd(playerId, "headsflipped", heads);
        ops.statAdd(playerId, "tailsflipped", count - heads);
        for (int r : wire) out.add(r == 0);
        coinResults.addAll(out);
        String name = flipTitle != null && !flipTitle.isEmpty() ? flipTitle : source.card.displayName();
        queue(Msgs.coinFlip(ops.gameId(), wire, name, heads + " heads", source.entityId));
        return out;
    }

    /**
     * "Flip a coin until you get tails": one coin screen shows the whole run; returns the number of heads (Python
     * {@code flip_until_tails}).
     */
    public int flipUntilTails(String flipTitle) {
        List<Integer> wire = new ArrayList<>();
        do {
            wire.add(ops.rng().nextBoolean() ? 0 : 1);
        } while (wire.get(wire.size() - 1) == 0);
        int heads = wire.size() - 1;
        ops.statAdd(playerId, "headsflipped", heads);
        ops.statAdd(playerId, "tailsflipped", 1);
        for (int r : wire) coinResults.add(r == 0);
        String name = flipTitle != null && !flipTitle.isEmpty() ? flipTitle : source.card.displayName();
        queue(Msgs.coinFlip(ops.gameId(), wire, name, heads + " heads", source.entityId));
        return heads;
    }

    /**
     * Applies a Special Condition (attr 200340). Asleep/Confused/Paralyzed are mutually exclusive and replace each
     * other; Poisoned/Burned stack with everything. Returns false for a target that is not in play.
     */
    public boolean applySpecialCondition(CardEntity target, String condition) {
        return applySpecialCondition(target, condition, 1);
    }

    /**
     * As {@link #applySpecialCondition(CardEntity, String)}, with {@code checkupCoins} coins flipped at Pokemon Checkup
     * for Asleep (waking needs all heads; Python {@code checkup_coins}).
     */
    public boolean applySpecialCondition(CardEntity target, String condition, int checkupCoins) {
        if (target == null || effectsBlocked(target)) return false;
        if (!visualTargets.contains(target.entityId)) visualTargets.add(target.entityId);
        List<String> current = target.conditions();
        List<String> exclusive = List.of(Attr.ASLEEP, Attr.CONFUSED, Attr.PARALYZED);
        if (exclusive.contains(condition)) {
            for (String other : exclusive) {
                if (other.equals(condition)) continue;
                current.remove(other);
                if (other.equals(Attr.ASLEEP)) ops.conditions().sleepCheckupCoins.remove(target.entityId);
                else ops.conditions().paralyzedSince.remove(target.entityId);
            }
        }
        if (!current.contains(condition)) current.add(condition);
        target.setConditions(current);
        switch (condition) {
            case Attr.ASLEEP -> ops.conditions().sleepCheckupCoins.put(target.entityId, Math.max(1, checkupCoins));
            case Attr.POISONED -> ops.conditions().poisonCounters.put(target.entityId, 1);
            case Attr.CONFUSED -> ops.conditions().confusionDamage.remove(target.entityId);
            case Attr.PARALYZED -> ops.conditions().paralyzedSince.put(target.entityId, ops.turn().turnNumber());
            default -> { }
        }
        // The executor diffs the full new array; its ctor requires a "Target" data effect.
        queue(Msgs.entityIdDataEffect(ops.gameId(), "Target", target.entityId), null, GameSequence.ADD_SPECIAL_CONDITION);
        queue(Msgs.conditionAttribute(ops.gameId(), target), null, GameSequence.ADD_SPECIAL_CONDITION);
        return true;
    }

    /** Locks the target's retreat through the opponent's next turn (cleared when it leaves the Active spot). */
    public void lockRetreat(CardEntity target) {
        if (target != null && !effectsBlocked(target)) ops.lockRetreat(target);
    }

    /** Pokemon in play (Active first, then Bench) for "mine", "opponent"/"theirs" or "both". */
    public List<CardEntity> pokemonInPlay(String side) {
        List<CardEntity> out = new ArrayList<>();
        if (side.equals("both")) {
            out.addAll(board().pokemonInPlay(playerId));
            out.addAll(board().pokemonInPlay(opponentId()));
        } else {
            out.addAll(board().pokemonInPlay(sideId(side)));
        }
        return out;
    }

    /** Benched Pokemon for "mine", "opponent"/"theirs" or "both". */
    public List<CardEntity> bench(String side) {
        List<CardEntity> out = new ArrayList<>();
        if (side.equals("both")) {
            out.addAll(board().benchPokemon(playerId));
            out.addAll(board().benchPokemon(opponentId()));
        } else {
            out.addAll(board().benchPokemon(sideId(side)));
        }
        return out;
    }

    /** The player id for "opponent"/"theirs", else the acting player (Python {@code _side_pid}). */
    public String sideId(String side) {
        return side.equals("opponent") || side.equals("theirs") ? opponentId() : playerId;
    }

    public int handSize(String side) {
        return board().cardsIn(sideId(side), "hand").size();
    }

    public int prizesTaken(String side) {
        return board().prizesTaken(sideId(side));
    }

    // ---- card choices and card movement (Python effects.py choose_cards / discard_cards / deck_top) ------------

    /**
     * Card pick for the acting player (Python {@code choose_cards}). Cards the chooser can click where they sit (own
     * hand, in-play Pokemon and their attachments, the Stadium) glow in place; anything else opens the full-screen
     * browser. {@code minimum} null means exactly {@code count} (or every card if fewer exist); 0 makes it optional.
     */
    public List<CardEntity> chooseCards(List<CardEntity> cards, int count, Integer minimum, String prompt) {
        if (cards.isEmpty() || count <= 0) return List.of();
        int min = minimum == null ? Math.min(count, cards.size()) : minimum;
        String src = source == null ? null : source.entityId;
        if (visibleInPlace(cards, playerId)) return ops.pickEntities(playerId, src, cards, count, min, prompt);
        return ops.pickCards(playerId, src, cards, count, min, prompt);
    }

    /** Python {@code _visible_in_place}: every card sits where the chooser can click it directly. */
    static boolean visibleInPlace(List<CardEntity> cards, String playerId) {
        for (CardEntity card : cards) {
            com.ptcgo.revival.game.model.Entity top = card;
            while (top.parent instanceof CardEntity holder) top = holder;
            if (!(top.parent instanceof com.ptcgo.revival.game.model.PlayArea area)) return false;
            String name = area.areaName();
            if ("hand".equals(name)) {
                if (!java.util.Objects.equals(card.owningPlayerId, playerId) || top != card) return false;
            } else if (!("activePokemonArea".equals(name) || "bench".equals(name) || "activeStadium".equals(name))) {
                return false;
            }
        }
        return true;
    }

    /** Energy attached to a Pokemon (Python {@code attached_energies}). */
    public List<CardEntity> attachedEnergies(CardEntity pokemon) {
        return pokemon == null ? List.of() : Board.attachedEnergies(pokemon);
    }

    /** Top {@code count} cards of a deck, topmost first; a pure read with no wire messages (Python {@code deck_top}). */
    public List<CardEntity> deckTop(int count, String deckOwner) {
        List<CardEntity> deck = board().cardsIn(deckOwner, "deck");
        List<CardEntity> out = new ArrayList<>();
        for (int i = deck.size() - 1; i >= 0 && out.size() < count; i--) out.add(deck.get(i));
        return out;
    }

    /**
     * Moves cards to their owner's discard pile (Python {@code discard_cards} / {@code _move_to_public_pile}). Entering
     * a public pile introduces the card to the opponent, and to the owner too when it left a face-down zone (deck,
     * Prizes); each move rides one GroupedMove bracket. Passive redirects and discard shields are not ported.
     */
    public void discardCards(List<CardEntity> cards) {
        for (CardEntity card : cards) {
            String owner = card.owningPlayerId != null ? card.owningPlayerId : playerId;
            var pile = board().area(owner, "discard");
            if (pile == null) continue;
            String from = card.parent instanceof com.ptcgo.revival.game.model.PlayArea a ? a.areaName() : null;
            boolean ownerBlind = "deck".equals(from) || "prizePile".equals(from);
            int position = pile.children.size();
            if (!board().moveCard(card.entityId, pile.entityId)) continue;
            Map<String, Object> intro = Msgs.entityIntroduced(ops.gameId(), card);
            queue(intro, board().opponentOf(owner), GameSequence.GROUPED_MOVE);
            if (ownerBlind) queue(intro, owner, GameSequence.GROUPED_MOVE);
            queue(Msgs.entityMoved(board(), card.entityId, pile.entityId, position), null, GameSequence.GROUPED_MOVE);
        }
    }

    /**
     * Discards {@code count} Energy attached to {@code pokemon} (Python {@code discard_energy_from}): all matching
     * energies when {@code count} covers them, otherwise the acting player chooses which.
     */
    public List<CardEntity> discardEnergyFrom(CardEntity pokemon, int count, java.util.function.Predicate<CardEntity> pred,
                                              Integer minimum, String prompt) {
        List<CardEntity> energies = new ArrayList<>();
        for (CardEntity e : attachedEnergies(pokemon)) if (pred == null || pred.test(e)) energies.add(e);
        if (energies.isEmpty() || count <= 0) return List.of();
        List<CardEntity> picked = energies.size() <= count ? energies
                : chooseCards(energies, count, minimum == null ? count : minimum, prompt);
        discardCards(picked);
        return picked;
    }

    /** Draws cards for the acting player; the drawer's bracket carries the face intros, the opponent's does not. */
    public List<CardEntity> draw(int count) {
        List<Board.Moved> drawn = board().drawCards(playerId, count);
        if (drawn.isEmpty()) return List.of();
        ops.statAdd(playerId, "cardsdrawn", drawn.size());
        List<Map<String, Object>> moves = new ArrayList<>();
        List<CardEntity> cards = new ArrayList<>();
        for (Board.Moved d : drawn) {
            moves.add(Msgs.entityMoved(board(), d.entityId(), d.destinationId(), d.position()));
            cards.add(d.card());
        }
        for (CardEntity c : cards) queue(Msgs.entityIntroduced(ops.gameId(), c), playerId, GameSequence.DRAW);
        queue(new Msgs.NestedSequence(GameSequence.GROUPED_MOVE, moves), null, GameSequence.DRAW);
        return cards;
    }

    /** Targeted selection: the acting player picks up to {@code count} (at least {@code minimum}) candidates. */
    public List<CardEntity> pick(List<CardEntity> candidates, int count, int minimum, String prompt) {
        if (candidates.isEmpty() || count <= 0) return List.of();
        return ops.pickEntities(playerId, source == null ? null : source.entityId, candidates, count, minimum, prompt);
    }

    // ---- turn-scoped effects (Python effects.py: effects_blocked, locks, temporary passives) --------------------

    /**
     * Whether an opposing attack effect on {@code target} is shielded (Python {@code effects_blocked}): only effects
     * against the other side count, and only during an attack.
     */
    public boolean effectsBlocked(CardEntity target) {
        if (target == null || java.util.Objects.equals(target.owningPlayerId, playerId) || !attack) return false;
        List<TempPassive.Installed> live;
        try {
            live = ops.turnState().livePassives();
        } catch (UnsupportedOperationException e) {
            return false;
        }
        for (TempPassive.Installed p : live) {
            CardEntity carrier = board().card(p.carrierId());
            if (carrier != null && p.passive().blocksAttackEffects(target, carrier, source)) return true;
        }
        return false;
    }

    /** The printed attacks of a Pokemon (PIE_ABILITIES rows of type Attack) as abilityIDs. */
    public static List<String> attackIds(CardEntity pokemon) {
        List<String> out = new ArrayList<>();
        if (pokemon == null) return out;
        for (var row : pokemon.pieAbilities()) {
            if (!"Attack".equals(row.path("abilityType").asText(""))) continue;
            String id = row.path("abilityID").asText("");
            if (!id.isEmpty() && !out.contains(id)) out.add(id);
        }
        return out;
    }

    /** "During your next turn, this Pokemon can't attack" (Python {@code lock_all_attacks}). */
    public void lockAllAttacks(CardEntity pokemon) {
        if (pokemon == null) return;
        for (String id : attackIds(pokemon)) ops.turnState().lockAttack(pokemon.entityId, id);
    }

    /** "The Defending Pokemon can't attack during your opponent's next turn" (Python {@code lock_defender_attacks}). */
    public boolean lockDefenderAttacks(CardEntity target) {
        CardEntity t = target != null ? target : defender();
        if (t == null || effectsBlocked(t)) return false;
        var state = ops.turnState();
        for (String id : attackIds(t)) state.lockAttackThrough(t.entityId, id, state.turnNumber + 1);
        return true;
    }

    /** Python {@code add_passive_through_opponents_turn}. */
    public void addPassiveThroughOpponentsTurn(CardEntity target, TempPassive passive) {
        if (target == null) return;
        var state = ops.turnState();
        state.addTemporaryPassive(passive, target.entityId, state.turnNumber + 1, attack);
    }

    /** Python {@code add_passive_through_own_next_turn}. */
    public void addPassiveThroughOwnNextTurn(CardEntity target, TempPassive passive) {
        if (target == null) return;
        var state = ops.turnState();
        state.addTemporaryPassive(passive, target.entityId, state.turnNumber + 2, attack);
    }

    /** "Energy can't be attached from your opponent's hand to the Defending Pokemon" (Python {@code restrict_attachments}). */
    public void restrictAttachments(CardEntity target) {
        if (target != null) ops.turnState().restrictAttachments(target.entityId, null);
    }

    /** Smokescreen: the target flips before attacking next turn; tails = no attack (Python {@code require_attack_flip}). */
    public void requireAttackFlip(CardEntity target) {
        if (target != null) ops.turnState().setAttackFlipCheck(target.entityId, null, title == null ? "" : title, 1);
    }

    /** "Take another turn after this one. (Skip Pokemon Checkup.)" (Python {@code take_extra_turn}). */
    public void takeExtraTurn() {
        ops.turnState().extraTurnPending = true;
    }

    /** Pokemon of a player knocked out by attacks during the last turn (Python {@code kos_suffered_last_turn}). */
    public int kosSufferedLastTurn(String pid) {
        int n = 0;
        for (var left : ops.turnState().pokemonLeftPlayLastTurn) {
            if (java.util.Objects.equals(left.ownerId(), pid) && Boolean.TRUE.equals(left.byAttack())) n++;
        }
        return n;
    }

    /** Removes every Special Condition (Python {@code cure_all_conditions}); true if any were removed. */
    public boolean cureAllConditions(CardEntity target) {
        if (target == null || target.conditions().isEmpty()) return false;
        target.setConditions(List.of());
        ops.conditions().clear(target.entityId);
        queue(Msgs.entityIdDataEffect(ops.gameId(), "Target", target.entityId), null, GameSequence.REMOVE_SPECIAL_CONDITION);
        queue(Msgs.conditionAttribute(ops.gameId(), target), null, GameSequence.REMOVE_SPECIAL_CONDITION);
        return true;
    }

    // ---- choices ------------------------------------------------------------------------------------------------

    /** Yes/No dialog (Python {@code ask_yes_no}). */
    public boolean askYesNo(String prompt) {
        return ops.promptChoice(playerId, prompt, List.of(com.ptcgo.revival.game.wire.GameConstants.PROMPT_YES,
                com.ptcgo.revival.game.wire.GameConstants.PROMPT_NO)) == 0;
    }

    /** "Choose 1" menu (Python {@code choose}); returns the picked index. */
    public int choose(String prompt, List<String> buttons) {
        return ops.promptChoice(playerId, prompt, buttons);
    }

    /** One Pokemon from the candidates (Python {@code choose_pokemon}); null when there are none. */
    public CardEntity choosePokemon(List<CardEntity> candidates, String prompt) {
        if (candidates == null || candidates.isEmpty()) return null;
        List<CardEntity> picked = chooseCards(candidates, 1, 1, prompt);
        return picked.isEmpty() ? candidates.get(0) : picked.get(0);
    }

    /** One Pokemon picked by another player (the opponent switching; Python {@code choose_pokemon(player_id=...)}). */
    public CardEntity choosePokemonFor(String pid, List<CardEntity> candidates, String prompt) {
        if (candidates == null || candidates.isEmpty()) return null;
        List<CardEntity> picked = ops.pickEntities(pid, source == null ? null : source.entityId, candidates, 1, 1, prompt);
        return picked.isEmpty() ? candidates.get(0) : picked.get(0);
    }

    /** Card pick in the browser over {@code display} with only {@code cards} selectable (Python {@code display_cards}). */
    public List<CardEntity> chooseCardsDisplayed(List<CardEntity> cards, List<CardEntity> display, int count,
                                                 Integer minimum, String prompt) {
        if ((cards.isEmpty() && display.isEmpty()) || count <= 0) return List.of();
        int min = minimum == null ? Math.min(count, cards.size()) : Math.min(minimum, cards.size());
        if (cards.isEmpty()) {
            // A look/search with nothing pickable still shows the cards.
            ops.pickCards(playerId, source == null ? null : source.entityId, cards, display, count, 0, prompt);
            return List.of();
        }
        return ops.pickCards(playerId, source == null ? null : source.entityId, cards, display, count, min, prompt);
    }

    // ---- zones --------------------------------------------------------------------------------------------------

    public List<CardEntity> hand(String pid) {
        return board().cardsIn(pid, "hand");
    }

    public List<CardEntity> discardPile(String pid) {
        return board().cardsIn(pid, "discard");
    }

    public List<CardEntity> deck(String pid) {
        return board().cardsIn(pid, "deck");
    }

    public CardEntity stadiumInPlay() {
        var area = board().globalArea("activeStadium");
        if (area == null) return null;
        for (var c : area.children) if (c instanceof CardEntity ce) return ce;
        return null;
    }

    /** Browses the deck (whole deck shown, matches selectable); no move or shuffle (Python {@code search_deck}). */
    public List<CardEntity> searchDeck(java.util.function.Predicate<CardEntity> pred, int count, int minimum, String prompt) {
        List<CardEntity> deck = deck(playerId);
        List<CardEntity> matches = new ArrayList<>();
        for (CardEntity c : deck) if (pred == null || pred.test(c)) matches.add(c);
        if (deck.isEmpty()) return List.of();
        return chooseCardsDisplayed(matches, deck, count, minimum, prompt);
    }

    /** Shuffles a deck and queues the Shuffled animation (Python {@code shuffle_deck}). */
    public void shuffleDeck(String pid) {
        String who = pid == null ? playerId : pid;
        board().shuffleDeck(who);
        var deck = board().area(who, "deck");
        if (deck != null) queue(Msgs.shuffled(ops.gameId(), deck.entityId), null, GameSequence.GROUPED_MOVE);
    }

    private void queueRevealBatch(List<Object[]> entries, String viewer) {
        for (Object[] e : entries) queue(Msgs.entityIntroduced(ops.gameId(), (CardEntity) e[0]), viewer, GameSequence.SERIAL_SEQUENCE);
        for (Object[] e : entries) {
            queue(Msgs.revealCardToAll(ops.gameId(), ((CardEntity) e[0]).entityId, true), viewer, GameSequence.GROUPED_MOVE);
            queue(e[1], viewer, GameSequence.GROUPED_MOVE);
        }
    }

    private void queueIntroAndMove(CardEntity card, String destId, int position) {
        queue(Msgs.entityIntroduced(ops.gameId(), card), null, GameSequence.SERIAL_SEQUENCE);
        queue(Msgs.entityMoved(board(), card.entityId, destId, position), null, GameSequence.GROUPED_MOVE);
    }

    /** Resets a Pokemon leaving play: effects, damage (Python reset_pokemon_damage). */
    private void resetLeavingPokemon(CardEntity card) {
        if (!card.isPokemon()) return;
        ops.clearPokemonState(card);
        card.set(Attr.HP, card.maxHp());
    }

    /** Moves cards into their owner's hand; a Pokemon brings its whole stack (Python {@code put_in_hand}). */
    public void putInHand(List<CardEntity> cards, boolean reveal) {
        List<CardEntity> expanded = new ArrayList<>();
        for (CardEntity c : cards) {
            if (!expanded.contains(c)) expanded.add(c);
            if (c.isPokemon() && c.parent instanceof com.ptcgo.revival.game.model.PlayArea) {
                for (CardEntity rider : Board.stackDescendants(c)) if (!expanded.contains(rider)) expanded.add(rider);
            }
        }
        Map<String, List<Object[]>> batches = new java.util.LinkedHashMap<>();
        for (CardEntity card : expanded) {
            String owner = card.owningPlayerId != null ? card.owningPlayerId : playerId;
            var hand = board().area(owner, "hand");
            if (hand == null) continue;
            int position = hand.children.size();
            if (!board().moveCard(card.entityId, hand.entityId)) continue;
            resetLeavingPokemon(card);
            Map<String, Object> move = Msgs.entityMoved(board(), card.entityId, hand.entityId, position);
            String opp = board().opponentOf(owner);
            if (reveal) {
                batches.computeIfAbsent(owner, k -> new ArrayList<>()).add(new Object[] {card, move});
                if (opp != null) batches.computeIfAbsent(opp, k -> new ArrayList<>()).add(new Object[] {card, move});
            } else {
                queue(Msgs.entityIntroduced(ops.gameId(), card), owner, null);
                queue(move, owner, null);
                if (opp != null) queue(move, opp, null);
            }
        }
        for (var e : batches.entrySet()) queueRevealBatch(e.getValue(), e.getKey());
    }

    /** Reveals cards where they sit to every viewer they are hidden from (Python {@code reveal_cards}). */
    public void revealCards(List<CardEntity> cards) {
        Map<String, List<Object[]>> batches = new java.util.LinkedHashMap<>();
        for (CardEntity card : cards) {
            if (!(card.parent instanceof com.ptcgo.revival.game.model.Entity parent)) continue;
            int position = Math.max(0, parent.children.indexOf(card));
            List<String> viewers = new ArrayList<>();
            for (String pid : board().playerIds) if (card.isHiddenFrom(pid)) viewers.add(pid);
            Map<String, Object> move = Msgs.entityMoved(board(), card.entityId, parent.entityId, position);
            for (String v : viewers) batches.computeIfAbsent(v, k -> new ArrayList<>()).add(new Object[] {card, move});
        }
        for (var e : batches.entrySet()) queueRevealBatch(e.getValue(), e.getKey());
    }

    /** Moves cards into a deck, then shuffles it (Python {@code shuffle_into_deck}). */
    public void shuffleIntoDeck(List<CardEntity> cards, String pid) {
        String who = pid == null ? playerId : pid;
        var deck = board().area(who, "deck");
        if (deck == null) return;
        for (CardEntity card : new ArrayList<>(cards)) {
            int position = deck.children.size();
            if (!board().moveCard(card.entityId, deck.entityId)) continue;
            resetLeavingPokemon(card);
            queue(Msgs.entityMoved(board(), card.entityId, deck.entityId, position), null, GameSequence.GROUPED_MOVE);
        }
        shuffleDeck(who);
    }

    /** Discards {@code count} random cards from a player's hand (Python {@code discard_random_from_hand}). */
    public List<CardEntity> discardRandomFromHand(String pid, int count) {
        List<CardEntity> hand = new ArrayList<>(hand(pid));
        if (hand.isEmpty() || count <= 0) return List.of();
        List<CardEntity> picks = new ArrayList<>();
        for (int i = 0; i < count && !hand.isEmpty(); i++) picks.add(hand.remove(ops.rng().nextInt(hand.size())));
        discardCards(picks);
        return picks;
    }

    /** Puts a Pokemon from a non-hand zone onto its owner's Bench (Python {@code bench_pokemon}). */
    public boolean benchPokemon(CardEntity card) {
        if (card == null || !card.isPokemon()) return false;
        String owner = card.owningPlayerId != null ? card.owningPlayerId : playerId;
        var bench = board().area(owner, "bench");
        if (bench == null || bench.children.size() >= ops.benchCapacity(owner)) return false;
        int position = board().freeBenchSlot(owner);
        if (!board().moveCard(card.entityId, bench.entityId)) return false;
        try {
            ops.turnState().markEnteredPlay(card.entityId);
        } catch (UnsupportedOperationException ignored) {
            // test stubs without turn state
        }
        queueIntroAndMove(card, bench.entityId, position);
        return true;
    }

    /** Attaches an Energy card from any zone (Python {@code attach_energy}; not the once-per-turn attach). */
    public boolean attachEnergy(CardEntity energy, CardEntity pokemon) {
        if (energy == null || pokemon == null) return false;
        int position = pokemon.children.size();
        if (!board().attachCard(energy.entityId, pokemon.entityId)) return false;
        try {
            energy.attachedOnTurn = ops.turnState().turnNumber;
        } catch (UnsupportedOperationException ignored) {
            // test stubs without turn state
        }
        queueIntroAndMove(energy, pokemon.entityId, position);
        return true;
    }

    /** Moves an attached Energy to another Pokemon in play (Python {@code move_energy}). */
    public boolean moveEnergy(CardEntity energy, CardEntity to) {
        if (energy == null || to == null || energy.parent == to) return false;
        int position = to.children.size();
        if (!board().attachCard(energy.entityId, to.entityId)) return false;
        queue(Msgs.entityMoved(board(), energy.entityId, to.entityId, position), null, GameSequence.GROUPED_MOVE);
        return true;
    }

    /**
     * Swaps a player's Active with one of their Benched Pokemon (Python {@code switch_active}): the leaving Active is
     * cleared of every effect, both moves ride one Retreat bracket.
     */
    public boolean switchActive(String pid, CardEntity newActive) {
        var activeArea = board().area(pid, "activePokemonArea");
        var bench = board().area(pid, "bench");
        CardEntity old = board().activePokemon(pid);
        if (activeArea == null || bench == null || old == null || newActive == null || newActive.parent != bench) return false;
        boolean hadConditions = !old.conditions().isEmpty();
        ops.clearPokemonState(old);
        String gid = ops.gameId();
        if (hadConditions) {
            queue(Msgs.entityIdDataEffect(gid, "Target", old.entityId), null, GameSequence.REMOVE_SPECIAL_CONDITION);
            queue(Msgs.conditionAttribute(gid, old), null, GameSequence.REMOVE_SPECIAL_CONDITION);
        }
        int slot = Board.benchSlotOf(newActive);
        board().moveCard(newActive.entityId, activeArea.entityId);
        board().moveCard(old.entityId, bench.entityId, slot);
        try {
            ops.turnState().markMovedToActive(newActive.entityId);
        } catch (UnsupportedOperationException ignored) {
            // test stubs without turn state
        }
        queue(Msgs.entityIdDataEffect(gid, "Retreating", old.entityId), null, GameSequence.RETREAT);
        queue(Msgs.entityIdDataEffect(gid, "NewActive", newActive.entityId), null, GameSequence.RETREAT);
        queue(Msgs.entityMoved(board(), newActive.entityId, activeArea.entityId, 0), null, GameSequence.RETREAT);
        queue(Msgs.entityMoved(board(), old.entityId, bench.entityId, slot), null, GameSequence.RETREAT);
        return true;
    }

    /**
     * Effect-driven evolution (Python {@code evolve_pokemon}): bypasses the may-evolve rules, introduces a deck-sourced
     * card to both viewers, then one Evolve bracket (From/Into + moves); damage carries over.
     */
    public boolean evolvePokemon(CardEntity target, CardEntity evolution) {
        if (target == null || evolution == null || !(target.parent instanceof com.ptcgo.revival.game.model.PlayArea area)) return false;
        int slot = Board.benchSlotOf(target);
        int damageTaken = Math.max(0, ops.maxHp(target) - target.hp());
        String gid = ops.gameId();
        CardEntity evoForIntro = evolution;
        if (!board().moveCard(evolution.entityId, area.entityId, slot)) return false;
        List<Map<String, Object>> moves = new ArrayList<>();
        moves.add(Msgs.entityIdDataEffect(gid, "From", target.entityId));
        moves.add(Msgs.entityIdDataEffect(gid, "Into", evolution.entityId));
        moves.add(Msgs.entityMoved(board(), evolution.entityId, area.entityId, slot));
        for (var attachment : new ArrayList<>(target.children)) {
            int position = evolution.children.size();
            board().attachCard(attachment.entityId, evolution.entityId);
            moves.add(Msgs.entityMoved(board(), attachment.entityId, evolution.entityId, position));
        }
        int position = evolution.children.size();
        board().attachCard(target.entityId, evolution.entityId);
        moves.add(Msgs.entityMoved(board(), target.entityId, evolution.entityId, position));
        target.set(Attr.HP, target.maxHp());
        if (damageTaken > 0) evolution.set(Attr.HP, Math.max(0, ops.maxHp(evolution) - damageTaken));
        queue(Msgs.entityIntroduced(gid, evoForIntro), null, GameSequence.SERIAL_SEQUENCE);
        queue(new Msgs.NestedSequence(GameSequence.EVOLVE, moves), null, GameSequence.SERIAL_SEQUENCE);
        if (damageTaken > 0) {
            queue(Msgs.hpAttribute(gid, evolution, ops.maxHp(evolution)));
            queue(Msgs.hpAttribute(gid, target, ops.maxHp(target)));
        }
        try {
            ops.turnState().markEnteredPlay(evolution.entityId);
        } catch (UnsupportedOperationException ignored) {
            // test stubs without turn state
        }
        boolean hadConditions = !target.conditions().isEmpty();
        ops.clearPokemonState(target);
        if (hadConditions) {
            queue(Msgs.entityIdDataEffect(gid, "Target", target.entityId), null, GameSequence.REMOVE_SPECIAL_CONDITION);
            queue(Msgs.conditionAttribute(gid, target), null, GameSequence.REMOVE_SPECIAL_CONDITION);
        }
        if (evolution.hp() <= 0 && !knockouts.contains(evolution)) knockouts.add(evolution);
        return true;
    }

    /** Whether a Pokemon is evolved with its previous stage underneath (Python {@code devolvable}). */
    public static CardEntity previousStage(CardEntity pokemon) {
        if (pokemon == null) return null;
        String from = pokemon.getString(Attr.EVOLUTION_LOGIC_FROM);
        if (from == null || from.isEmpty()) return null;
        for (var c : pokemon.children) {
            if (c instanceof CardEntity ce && ce.isPokemon() && from.equals(ce.getString(Attr.EVOLUTION_LOGIC_NAME))) return ce;
        }
        return null;
    }

    /**
     * One devolution step (Python {@code devolve_pokemon(steps=1)}): the top evolution card goes to its owner's
     * {@code destination} and the previous stage takes the spot with the damage. Returns the removed card or null.
     */
    public CardEntity devolvePokemon(CardEntity pokemon, String destination) {
        CardEntity prev = previousStage(pokemon);
        if (prev == null || !(pokemon.parent instanceof com.ptcgo.revival.game.model.PlayArea area)) return null;
        var dest = board().area(pokemon.owningPlayerId, destination);
        if (dest == null) return null;
        String gid = ops.gameId();
        int damageTaken = Math.max(0, ops.maxHp(pokemon) - pokemon.hp());
        int slot = Board.benchSlotOf(pokemon);
        List<Map<String, Object>> inner = new ArrayList<>();
        inner.add(Msgs.entityIdDataEffect(gid, "From", pokemon.entityId));
        inner.add(Msgs.entityIdDataEffect(gid, "Into", prev.entityId));
        board().moveCard(prev.entityId, area.entityId, slot);
        inner.add(Msgs.entityMoved(board(), prev.entityId, area.entityId, slot));
        for (var other : new ArrayList<>(pokemon.children)) {
            int position = prev.children.size();
            board().attachCard(other.entityId, prev.entityId);
            inner.add(Msgs.entityMoved(board(), other.entityId, prev.entityId, position));
        }
        int position = dest.children.size();
        board().moveCard(pokemon.entityId, dest.entityId);
        inner.add(Msgs.entityMoved(board(), pokemon.entityId, dest.entityId, position));
        ops.clearPokemonState(pokemon);
        pokemon.set(Attr.HP, pokemon.maxHp());
        int prevMax = ops.maxHp(prev);
        int prevHp = Math.max(0, prevMax - damageTaken);
        prev.set(Attr.HP, prevHp);
        inner.add(Msgs.attributeModified(gid, prev.entityId, Attr.HP, prevHp, prevMax));
        inner.add(Msgs.hpAttribute(gid, pokemon, pokemon.maxHp()));
        queue(new Msgs.NestedSequence(GameSequence.DEVOLVE, inner), null, GameSequence.SERIAL_SEQUENCE);
        knockouts.remove(pokemon);
        if (prevHp <= 0 && !knockouts.contains(prev)) knockouts.add(prev);
        return pokemon;
    }

    /** Discards the Stadium in play to its owner's discard pile (Python {@code discard_stadium}). */
    public CardEntity discardStadium() {
        CardEntity stadium = stadiumInPlay();
        if (stadium == null) return null;
        String owner = stadium.owningPlayerId != null ? stadium.owningPlayerId : playerId;
        var discard = board().area(owner, "discard");
        if (discard == null) return null;
        int position = discard.children.size();
        if (!board().moveCard(stadium.entityId, discard.entityId)) return null;
        queue(Msgs.entityMoved(board(), stadium.entityId, discard.entityId, position));
        return stadium;
    }
}
