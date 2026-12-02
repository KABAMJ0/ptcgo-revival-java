package com.ptcgo.revival.game.effects;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ptcgo.revival.catalog.Catalog;
import com.ptcgo.revival.game.engine.TurnState;
import com.ptcgo.revival.game.model.Board;
import com.ptcgo.revival.game.model.CardEntity;
import com.ptcgo.revival.game.model.Entity;
import com.ptcgo.revival.game.wire.Attr;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

/**
 * Evolving Skies (SWSH7) attacks resolved through the registry on a synthetic board, with a real {@link TurnState}
 * so the locks, temporary passives and extra turns they install can be checked.
 */
class Swsh7AttacksTest {
    private static final ObjectMapper M = new ObjectMapper();
    private static final String A = "00000000-0000-0000-0000-00000000000a";
    private static final String B = "00000000-0000-0000-0000-00000000000b";
    private static final int FIRE = 6, LIGHTNING = 8, PSYCHIC = 10, WATER = 11;

    static final class Ops implements SessionOps {
        final Board board;
        final RandomGenerator rng;
        final EffectRegistry registry = Swsh7Attacks.register(EffectRegistry.empty());
        final ConditionState conditions = new ConditionState();
        final TurnState turn = new TurnState();
        /** Answers for promptChoice, in order; 0 once exhausted. */
        final Deque<Integer> choices = new ArrayDeque<>();
        final List<String> prompts = new ArrayList<>();

        Ops(Board board, RandomGenerator rng) {
            this.board = board;
            this.rng = rng;
            turn.turnNumber = 3;
            turn.activePlayerId = A;
        }

        public String gameId() { return "game"; }
        public Board board() { return board; }
        public TurnStateView turn() { return turn; }
        @Override public TurnState turnState() { return turn; }
        public RandomGenerator rng() { return rng; }
        public EffectRegistry registry() { return registry; }
        public ConditionState conditions() { return conditions; }
        public void statAdd(String playerId, String key, int amount) {}
        public void statMax(String playerId, String key, int value) {}
        public void creditCardDamage(String playerId, CardEntity attacker, int amount) {}
        public void recordDamage(String targetId, int dealt, boolean byAttack) {}
        public void markHealed(String entityId) {}
        public int maxHp(CardEntity pokemon) { return pokemon.maxHp(); }
        @Override public void lockRetreat(CardEntity target) { turn.lockRetreat(target.entityId, turn.turnNumber + 1); }

        public List<CardEntity> pickEntities(String p, String s, List<CardEntity> c, int n, int min, String prompt) {
            return new ArrayList<>(c.subList(0, Math.min(n, c.size())));
        }

        @Override
        public List<CardEntity> pickCards(String p, String s, List<CardEntity> c, int n, int min, String prompt) {
            return new ArrayList<>(c.subList(0, Math.min(n, c.size())));
        }

        @Override
        public int promptChoice(String playerId, String prompt, List<String> buttons) {
            prompts.add(prompt);
            Integer next = choices.poll();
            return next == null ? 0 : Math.min(next, buttons.size() - 1);
        }

        @Override
        public List<DamageModifier> damageModifiers() {
            List<DamageModifier> out = new ArrayList<>(registry.damageModifiers());
            out.addAll(TempPassive.modifiers(turn.livePassives(), board::card));
            return out;
        }
    }

    /** Attacker = A's Active, defender = B's Active; HP 200 unless given. */
    static final class Game {
        final Board board;
        final Ops ops;
        CardEntity attacker;
        CardEntity defender;
        EffectContext ctx;

        Game(RandomGenerator rng) {
            board = new Board("11111111-1111-1111-1111-111111111111", List.of(A, B), rng);
            ops = new Ops(board, rng);
            attacker = place(A, "activePokemonArea", pokemon("Attacker", 200, 0, List.of("Basic"), PSYCHIC));
            defender = place(B, "activePokemonArea", pokemon("Target", 200, 0, List.of("Basic"), WATER));
        }

        Game() {
            this(new Random(1));
        }

        CardEntity place(String owner, String area, Catalog.Card card) {
            CardEntity c = new CardEntity(board.newId(), card, owner);
            board.addCardToArea(c, board.area(owner, area));
            return c;
        }

        CardEntity energy(CardEntity pokemon, int type) {
            CardEntity e = place(pokemon.owningPlayerId, "hand", energyCard(type));
            assertTrue(board.attachCard(e.entityId, pokemon.entityId));
            return e;
        }

        CardEntity bench(String owner, String name, int hp) {
            return place(owner, "bench", pokemon(name, hp, 0, List.of("Basic"), WATER));
        }

        void damage(CardEntity p, int amount) {
            p.set(Attr.HP, p.hp() - amount);
        }

        void resolve(String abilityId, int printed) {
            EffectRegistry.AttackSpec spec = ops.registry.attack(abilityId);
            assertNotNull(spec, "attack registered: " + abilityId);
            ctx = new EffectContext(ops, A, attacker, abilityId, "Test", printed, true);
            spec.effect().resolve(ctx);
        }

        int dealt() {
            return defender.maxHp() - defender.hp();
        }
    }

    private static int guidSeq;

    static Catalog.Card pokemon(String logicName, int hp, int stage, List<String> subtypes, int type) {
        return pokemon(logicName, hp, stage, subtypes, type, null, List.of());
    }

    static Catalog.Card pokemon(String logicName, int hp, int stage, List<String> subtypes, int type, String evolvesFrom,
                                List<String> attackIds) {
        String guid = String.format("cccccccc-0000-4000-8000-%012d", ++guidSeq);
        ObjectNode n = M.createObjectNode();
        put(n, 10140, "json", "{\"id\": \"" + logicName + "\"}");
        put(n, 200000, "string", guid);
        put(n, 200300, "int", Attr.CT_POKEMON);
        put(n, Attr.EVOLUTION_LOGIC_NAME, "string", logicName);
        if (evolvesFrom != null) put(n, Attr.EVOLUTION_LOGIC_FROM, "string", evolvesFrom);
        put(n, Attr.HP, "int", hp);
        put(n, Attr.STAGE, "int", stage);
        put(n, Attr.POKEMON_TYPES, "json", "[" + type + "]");
        put(n, 200590, "json", "[]");
        put(n, 200600, "int", -1);
        put(n, 200800, "int", 1);
        if (!attackIds.isEmpty()) {
            ArrayNode rows = M.createArrayNode();
            for (String id : attackIds) rows.addObject().put("abilityType", "Attack").put("abilityID", id).put("title", "A");
            put(n, Attr.PIE_ABILITIES, "json", rows.toString());
        }
        return new Catalog.Card(guid, "TEST", logicName, "TEST", 1, "pokemon", subtypes, List.of(), n);
    }

    static Catalog.Card energyCard(int type) {
        ObjectNode n = M.createObjectNode();
        put(n, 10140, "json", "{\"id\": \"Energy\"}");
        put(n, 200300, "int", Attr.CT_ENERGY);
        put(n, Attr.POKEMON_TYPES, "json", "[" + type + "]");
        put(n, 201040, "json", "{\"options\": [[" + type + "]]}");
        return new Catalog.Card(String.format("ffffffff-0000-4000-8000-%012d", type), "TEST", "Energy", "TEST", 1,
                "energy", List.of("Basic"), List.of(), n);
    }

    static Catalog.Card trainerCard(String name, int trainerType) {
        String guid = String.format("aaaaaaaa-0000-4000-8000-%012d", ++guidSeq);
        ObjectNode n = M.createObjectNode();
        put(n, 10140, "json", "{\"id\": \"" + name + "\"}");
        put(n, 200300, "int", Attr.CT_TRAINER);
        put(n, Attr.TRAINER_TYPE, "int", trainerType);
        return new Catalog.Card(guid, "TEST", name, "TEST", 1, "trainer", List.of("Item"), List.of(), n);
    }

    private static void put(ObjectNode n, int id, String type, Object v) {
        ObjectNode a = n.putObject(String.valueOf(id));
        a.put("type", type);
        if (v instanceof Integer i) a.put("value", i);
        else a.put("value", String.valueOf(v));
    }

    static int countCards(Entity e) {
        int n = e instanceof CardEntity ? 1 : 0;
        for (Entity c : e.children) n += countCards(c);
        return n;
    }

    // ---- registration ------------------------------------------------------------------------------------------

    @Test
    void registersEveryEffectAttackOfTheSetPlusTheScrollAttacks() {
        EffectRegistry r = Swsh7Attacks.register(EffectRegistry.empty());
        assertEquals(208, r.attackIds().size());
        assertEquals(1, r.grantedBy(Swsh7Attacks.FLYING_DRAGON_SCROLL).size());
        assertEquals(1, r.grantedBy(Swsh7Attacks.FANGED_DRAGON_SCROLL).size());
        assertTrue(r.isGrantedAttackId("2b392ec8-2bc5-552f-91db-c6ec13d0d749"));
        assertTrue(r.isGrantedAttackId("c1f5fe9a-9805-508d-b665-a78d9e9e4966"));
    }

    /**
     * Every registered attack resolves on a busy board without throwing, never creates or destroys cards, and
     * never leaves HP outside [0, max].
     */
    @Test
    void everyAttackResolvesOnABusyBoard() {
        EffectRegistry all = Swsh7Attacks.register(EffectRegistry.empty());
        List<String> failures = new ArrayList<>();
        for (String id : new TreeSet<>(all.attackIds())) {
            for (int seed = 0; seed < 3; seed++) {
                Game g = new Game(new Random(seed * 31L + id.hashCode()));
                for (int t : List.of(FIRE, LIGHTNING, WATER, PSYCHIC)) g.energy(g.attacker, t);
                g.energy(g.defender, WATER);
                CardEntity myBench = g.bench(A, "MyBench", 120);
                g.energy(myBench, FIRE);
                g.damage(myBench, 30);
                CardEntity theirBench = g.bench(B, "TheirBench", 60);
                g.damage(theirBench, 20);
                g.bench(B, "TheirBenchV", 220);
                g.damage(g.defender, 40);
                for (String p : List.of(A, B)) {
                    for (int i = 0; i < 6; i++) g.place(p, "deck", i % 2 == 0 ? energyCard(i % 3 == 0 ? FIRE : LIGHTNING)
                            : pokemon("Deck" + i, 70, 0, List.of("Basic"), PSYCHIC));
                    g.place(p, "deck", trainerCard("DeckItem", 0));
                    for (int i = 0; i < 3; i++) g.place(p, "hand", i == 0 ? trainerCard("HandItem", 0) : energyCard(WATER));
                    g.place(p, "discard", energyCard(PSYCHIC));
                    g.place(p, "discard", pokemon("Discarded", 60, 0, List.of("Basic"), FIRE));
                    for (int i = 0; i < 3; i++) g.place(p, "prizePile", energyCard(FIRE));
                }
                int before = countCards(g.board.playmat);
                try {
                    g.resolve(id, 30);
                    assertEquals(before, countCards(g.board.playmat), "card count");
                    for (String p : List.of(A, B)) {
                        for (CardEntity poke : g.board.pokemonInPlay(p)) {
                            assertTrue(poke.hp() <= poke.maxHp(), "hp above max");
                        }
                    }
                } catch (Throwable t) {
                    failures.add(id + " seed " + seed + ": " + t);
                }
            }
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    // ---- behaviours --------------------------------------------------------------------------------------------

    @Test
    void electronCrushDiscardsThreeLightningForTheBonus() {
        Game g = new Game();
        for (int i = 0; i < 3; i++) g.energy(g.attacker, LIGHTNING);
        g.ops.choices.add(0); // yes
        g.resolve("54d22dfe-f0ea-5dc9-9a35-473fc4e1042e", 100);
        assertEquals(200, g.dealt());
        assertTrue(Board.attachedEnergies(g.attacker).isEmpty());
        assertEquals(3, g.board.cardsIn(A, "discard").size());
    }

    @Test
    void electronCrushWithoutTheDiscardDoesThePrintedDamage() {
        Game g = new Game();
        for (int i = 0; i < 3; i++) g.energy(g.attacker, LIGHTNING);
        g.ops.choices.add(1); // no
        g.resolve("54d22dfe-f0ea-5dc9-9a35-473fc4e1042e", 100);
        assertEquals(100, g.dealt());
        assertEquals(3, Board.attachedEnergies(g.attacker).size());
    }

    @Test
    void gigaImpactLocksTheAttackersOwnAttacks() {
        Game g = new Game();
        String giga = "aa63c461-2e2e-577f-bbef-7ad4a66ba147";
        g.board.cardsIn(A, "activePokemonArea").forEach(c -> g.board.moveCard(c.entityId, g.board.area(A, "discard").entityId));
        g.attacker = g.place(A, "activePokemonArea", pokemon("ArctovishV", 210, 0, List.of("Basic", "V"), WATER, null,
                List.of("1b6c96ff-18e2-5287-8404-ac6af9ab1d3f", giga)));
        g.resolve(giga, 220);
        assertEquals(200, g.dealt()); // 200 HP defender knocked to 0
        assertTrue(g.ops.turn.attackLocked(g.attacker.entityId, giga));
        assertTrue(g.ops.turn.attackLocked(g.attacker.entityId, "1b6c96ff-18e2-5287-8404-ac6af9ab1d3f"));
    }

    @Test
    void ancientFreezeLocksOnlyAPokemonVDefender() {
        String freeze = "1b6c96ff-18e2-5287-8404-ac6af9ab1d3f";
        String defAttack = "99999999-0000-4000-8000-0000000000aa";
        for (boolean isV : List.of(true, false)) {
            Game g = new Game();
            g.board.moveCard(g.defender.entityId, g.board.area(B, "discard").entityId);
            g.defender = g.place(B, "activePokemonArea", pokemon("Def", 200, 0,
                    isV ? List.of("Basic", "V") : List.of("Basic"), WATER, null, List.of(defAttack)));
            g.resolve(freeze, 80);
            assertEquals(80, g.dealt());
            assertEquals(isV, g.ops.turn.attackLocked(g.defender.entityId, defAttack), "V=" + isV);
        }
    }

    @Test
    void frostBarrierReducesDamageDuringTheOpponentsTurn() {
        Game g = new Game();
        g.resolve("746c7d1c-d5e8-5fac-9dc2-5389a844dad6", 80);
        assertEquals(1, g.ops.turn.livePassives().size());
        // Opponent's turn: B's Active attacks A's Avalugg.
        g.ops.turn.turnNumber = 4;
        g.ops.turn.activePlayerId = B;
        int before = g.attacker.hp();
        new EffectContext(g.ops, B, g.defender, "x", "Hit", 100, true).dealDamage();
        assertEquals(70, before - g.attacker.hp());
        // After that turn it is gone.
        g.ops.turn.turnNumber = 5;
        assertTrue(g.ops.turn.livePassives().isEmpty());
    }

    @Test
    void blockfacePreventsDamageFromBasicPokemonOnly() {
        Game g = new Game();
        g.resolve("0f415fc3-ce8f-546e-968c-1bd18cbf77fb", 70);
        g.ops.turn.turnNumber = 4;
        g.ops.turn.activePlayerId = B;
        int before = g.attacker.hp();
        new EffectContext(g.ops, B, g.defender, "x", "Hit", 100, true).dealDamage();
        assertEquals(before, g.attacker.hp());
        CardEntity stage1 = g.place(B, "bench", pokemon("Evo", 120, 1, List.of("Stage 1"), WATER));
        new EffectContext(g.ops, B, stage1, "x", "Hit", 100, true).dealDamage(100, g.attacker, false);
        assertEquals(100, before - g.attacker.hp());
    }

    @Test
    void huntingClawKnocksOutAPokemonWithSixtyHpOrLess() {
        Game g = new Game();
        CardEntity weak = g.bench(B, "Weak", 60);
        g.resolve("0a3d4dff-39b8-5b49-b68e-5cb74352b9c6", 0);
        assertEquals(List.of(weak), g.ctx.knockouts);
        assertEquals(0, g.dealt());
    }

    @Test
    void yogaLoopKnockOutGrantsAnotherTurn() {
        Game g = new Game();
        g.board.moveCard(g.defender.entityId, g.board.area(B, "discard").entityId);
        g.defender = g.place(B, "activePokemonArea", pokemon("Low", 20, 0, List.of("Basic"), WATER));
        g.resolve("0a77439c-b594-562e-bdd4-35ee872da60c", 0);
        assertTrue(g.ops.turn.extraTurnPending);

        Game h = new Game();
        h.resolve("0a77439c-b594-562e-bdd4-35ee872da60c", 0);
        assertEquals(20, h.dealt());
        assertFalse(h.ops.turn.extraTurnPending);
    }

    @Test
    void wakeUpSlapAddsNinetyAndCuresTheDefender() {
        Game g = new Game();
        g.defender.set(Attr.SPECIAL_CONDITIONS, M.valueToTree(List.of(Attr.ASLEEP)));
        g.resolve("5fe6699c-4f4a-50f8-b186-931cf6d9d075", 30);
        assertEquals(120, g.dealt());
        assertTrue(g.defender.conditions().isEmpty());
    }

    @Test
    void boomburstHitsEveryOpposingPokemon() {
        Game g = new Game();
        CardEntity b1 = g.bench(B, "B1", 100);
        CardEntity mine = g.bench(A, "Mine", 100);
        g.resolve("a78b4e36-4ad5-59ab-b19c-763d4245208e", 0);
        assertEquals(20, g.dealt());
        assertEquals(80, b1.hp());
        assertEquals(100, mine.hp());
    }

    @Test
    void shiftadieuReturnsADamagedDefenderAndItsCardsToHand() {
        Game g = new Game();
        g.energy(g.defender, WATER);
        g.resolve("44e7abc4-d32d-5ea9-908e-edc4e585c071", 0);
        assertTrue(g.board.cardsIn(B, "activePokemonArea").contains(g.defender), "undamaged stays");

        g.damage(g.defender, 10);
        g.resolve("44e7abc4-d32d-5ea9-908e-edc4e585c071", 0);
        assertTrue(g.board.cardsIn(B, "hand").contains(g.defender));
        assertEquals(2, g.board.cardsIn(B, "hand").size());
    }

    @Test
    void rewindBeamDevolvesAnEvolvedDefender() {
        Game g = new Game();
        g.board.moveCard(g.defender.entityId, g.board.area(B, "discard").entityId);
        CardEntity basic = g.place(B, "hand", pokemon("Base", 70, 0, List.of("Basic"), WATER));
        CardEntity evo = g.place(B, "activePokemonArea", pokemon("Evo", 300, 1, List.of("Stage 1"), WATER, "Base", List.of()));
        assertTrue(g.board.attachCard(basic.entityId, evo.entityId));
        g.defender = evo;
        g.resolve("59f3a96f-6384-5b45-85b1-f35efe8f9570", 180);
        assertTrue(g.board.cardsIn(B, "hand").contains(evo));
        assertTrue(g.board.cardsIn(B, "activePokemonArea").contains(basic));
    }

    @Test
    void mirrorPainCopiesTheBenchedPokemonsCounters() {
        Game g = new Game();
        CardEntity mine = g.bench(A, "Mine", 100);
        g.damage(mine, 50);
        g.resolve("7d7607e6-a643-5b9b-9252-7da68ae4d2bd", 0);
        assertEquals(50, g.dealt());
    }

    @Test
    void maxBurstAddsEightyPerDiscardedFireOrLightning() {
        Game g = new Game();
        g.energy(g.attacker, FIRE);
        g.energy(g.attacker, LIGHTNING);
        g.energy(g.attacker, WATER);
        g.board.moveCard(g.defender.entityId, g.board.area(B, "discard").entityId);
        g.defender = g.place(B, "activePokemonArea", pokemon("Big", 400, 0, List.of("Basic"), WATER));
        g.resolve("c64c6480-234d-5b2a-a227-3402d034c4be", 20);
        assertEquals(180, g.dealt());
        assertEquals(1, Board.attachedEnergies(g.attacker).size());
    }

    @Test
    void shadowFlickerAddsAPrizeOnTheDefender() {
        Game g = new Game();
        g.resolve("5350f7c2-f0f4-5b58-a81c-c19a1657a415", 10);
        var live = g.ops.turn.livePassives();
        assertEquals(1, live.size());
        assertEquals(1, live.get(0).passive().extraPrizes(g.defender, g.defender));
        assertEquals(5, live.get(0).expiresAfterTurn());
    }

    @Test
    void callForFamilyBenchesABasicFromTheDeck() {
        Game g = new Game();
        g.place(A, "deck", energyCard(FIRE));
        CardEntity basic = g.place(A, "deck", pokemon("Kid", 50, 0, List.of("Basic"), WATER));
        g.resolve("5ac656ec-2f3e-558a-b950-e083483a6f67", 0);
        assertTrue(g.board.cardsIn(A, "bench").contains(basic));
        assertEquals(1, g.board.cardsIn(A, "deck").size());
    }

    @Test
    void mountainSwingMillsThreeFromTheAttackersDeck() {
        Game g = new Game();
        for (int i = 0; i < 5; i++) g.place(A, "deck", energyCard(FIRE));
        g.resolve("e5e8c564-b55e-5c05-903a-3f4ddd94a8e6", 180);
        assertEquals(2, g.board.cardsIn(A, "deck").size());
        assertEquals(3, g.board.cardsIn(A, "discard").size());
        assertEquals(180, g.dealt());
    }
}
