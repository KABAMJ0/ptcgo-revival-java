package com.ptcgo.revival.game.effects;

import static com.ptcgo.revival.game.effects.AttackEffects.ConditionOptions;
import static com.ptcgo.revival.game.wire.Attr.ASLEEP;
import static com.ptcgo.revival.game.wire.Attr.BURNED;
import static com.ptcgo.revival.game.wire.Attr.CONFUSED;
import static com.ptcgo.revival.game.wire.Attr.PARALYZED;
import static com.ptcgo.revival.game.wire.Attr.POISONED;

import com.ptcgo.revival.game.engine.TurnState;
import com.ptcgo.revival.game.model.Board;
import com.ptcgo.revival.game.model.CardEntity;
import com.ptcgo.revival.game.wire.Attr;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Evolving Skies (SWSH7) attacks, ported from the Python card scripts in {@code ptcgo/game/scripts/cards/SWSH7/}.
 * Every Pokemon attack of the set that has an effect is registered (206), each with the abilityID the Python
 * definitions assign; the two Scroll Tools' granted attacks are registered by {@link #registerGranted}. Plain-damage
 * attacks need no registration. Helper names follow the Python function each one mirrors.
 */
public final class Swsh7Attacks {
    private Swsh7Attacks() {}

    static final int FIRE = 6, LIGHTNING = 8, PSYCHIC = 10, WATER = 11;

    private static void reg(EffectRegistry r, String abilityId, AttackEffect effect) {
        r.attack(abilityId, EffectRegistry.AttackSpec.of(effect));
    }

    private static void regIf(EffectRegistry r, String abilityId, AttackEffect effect, PlayCondition condition) {
        r.attack(abilityId, new EffectRegistry.AttackSpec(effect, condition, false, false, false));
    }

    public static EffectRegistry register(EffectRegistry r) {
        // Ampharos_56 "Thunder Shock" 40
        reg(r, "8289b525-c201-5939-8e96-6046af067490", AttackEffects.condition(true, 1, 1, PARALYZED));
        // Ampharos_56 "Electron Crush" 100
        reg(r, "54d22dfe-f0ea-5dc9-9a35-473fc4e1042e", electronCrush());
        // Appletun_121 "Thick Mucus" 70
        reg(r, "dd6c0fee-0209-5c80-8260-9c0dc780127d", thickMucus());
        // Appletun_121 "Fighting Tackle" 80
        reg(r, "fdb350e8-aed1-5c47-abb0-235beb2ef5c3", AttackEffects.bonusIf(Counters.defenderIsV(), 80, null, false));
        // ArctovishV_176 "Ancient Freeze" 80
        reg(r, "1b6c96ff-18e2-5287-8404-ac6af9ab1d3f", lockDefenderIf(ctx -> Counters.defenderIsV().test(ctx) || Counters.defenderIsGx().test(ctx)));
        // ArctovishV_176 "Giga Impact" 220
        reg(r, "aa63c461-2e2e-577f-bbef-7ad4a66ba147", lockSelf());
        // ArctovishV_48 "Ancient Freeze" 80
        reg(r, "98ce4ef3-4268-55b7-9558-12494ca74fc5", lockDefenderIf(ctx -> Counters.defenderIsV().test(ctx) || Counters.defenderIsGx().test(ctx)));
        // ArctovishV_48 "Giga Impact" 220
        reg(r, "86ad32e6-0ed0-5e0a-9dab-56f2c15138a2", lockSelf());
        // Avalugg_45 "Frost Barrier" 80
        reg(r, "746c7d1c-d5e8-5fac-9dc2-5389a844dad6", protect(Passives.Shield.reduce(30)));
        // Boldore_87 "Protect" 0
        reg(r, "35b7f46d-5e93-5d9f-828a-af3f9f2f44af", flipProtection(Passives.Shield.prevent(true)));
        // Braviary_137 "Valiant Talons" 30
        reg(r, "6ee92f92-8af2-5192-9b0a-8021182f2050", AttackEffects.bonusIf(activeIs(Swsh7Attacks::isEvolution), 60, null, false));
        // Braviary_137 "Brave Bird" 150
        reg(r, "b8df53db-5664-5629-ab02-cb0c18c5ce4d", AttackEffects.recoil(50));
        // Cresselia_228 "Crescent Glow" 0
        reg(r, "28f97f69-2116-55fa-98d0-f71905cdf792", crescentGlow());
        // Cresselia_228 "Photon Laser" 30
        reg(r, "d2b930e8-8651-5ad5-a05b-4d6ca317f39a", AttackEffects.bonusIf(ctx -> Counters.countEnergy("mine").count(ctx) >= 5, 90, null, false));
        // Crustle_12 "X-Scissor" 30
        reg(r, "cbd0ed06-7ac8-5910-bb5b-09d8b92c1f58", AttackEffects.flipBonus(60, 1));
        // Cryogonal_43 "Element Chain" 0
        reg(r, "ebbec922-103d-5624-9bae-293331a28b08", lookTopAttachEnergy(6, Swsh7Attacks::isBasicEnergy));
        // Deino_113 "Call for Family" 0
        reg(r, "5ac656ec-2f3e-558a-b950-e083483a6f67", searchToBench(Board::isBasicPokemon, 1));
        // Dialga_112 "Chrono Wind" 80
        reg(r, "8da2c2c9-bf80-5a8c-ab26-1aac4481090b", lockDefenderIf(Counters.defenderIsV()));
        // DracozoltV_178 "Primeval Beak" 30
        reg(r, "1fa4dacf-aaf6-5db6-a558-29f20684d6af", primevalBeak());
        // DracozoltV_178 "Mountain Swing" 180
        reg(r, "e5e8c564-b55e-5c05-903a-3f4ddd94a8e6", AttackEffects.mill(3, false));
        // DracozoltV_58 "Primeval Beak" 30
        reg(r, "7675a942-f374-556c-bae1-565c609ae31d", primevalBeak());
        // DracozoltV_58 "Mountain Swing" 180
        reg(r, "e84d9a44-214f-55b1-851a-f0c87a6dc71a", AttackEffects.mill(3, false));
        // DragoniteV_191 "Shred" 50
        reg(r, "f6a7b3e2-3fb6-5cc0-ba0d-cc5de847da9e", ignoringTargetEffects());
        // DragoniteV_191 "Dragon Gale" 250
        reg(r, "160e831b-05e9-5e0f-8609-4d7fe4278047", dragonGale());
        // DragoniteV_192 "Shred" 50
        reg(r, "4579b6d6-b318-5e7f-848c-85f8fb62d20f", ignoringTargetEffects());
        // DragoniteV_192 "Dragon Gale" 250
        reg(r, "55d1334c-3a95-5cab-8886-4e730bb368a3", dragonGale());
        // Drampa_119 "Berserk" 70
        reg(r, "f1491462-bf81-5eb9-90d1-2e0daa1dd8fa", AttackEffects.bonusIf(ctx -> anyDamaged(ctx, ctx.bench("mine")), 90, null, false));
        // DuraludonVMAX_123 "G-Max Pulverization" 220
        reg(r, "49d9973e-bf71-5b59-977d-2f3602f170c9", ignoringTargetEffects());
        // DuraludonVMAX_219 "G-Max Pulverization" 220
        reg(r, "2c01900a-17cd-50fe-8ffd-d11c715ee1eb", ignoringTargetEffects());
        // DuraludonVMAX_220 "G-Max Pulverization" 220
        reg(r, "8e703e6b-bcd0-522d-8e5a-56f4580dd349", ignoringTargetEffects());
        // DuraludonV_122 "Breaking Swipe" 140
        reg(r, "46308747-f366-53d8-b74c-548c382468d6", debuffDefender(30));
        // DuraludonV_197 "Breaking Swipe" 140
        reg(r, "f1821473-eedc-5e55-b233-77b070cc5705", debuffDefender(30));
        // DuraludonV_198 "Breaking Swipe" 140
        reg(r, "1c14b35b-508c-5e0b-b49e-e76c1b875de8", debuffDefender(30));
        // Dwebble_11 "Sharp Claws" 10
        reg(r, "d6c52beb-559f-5d6c-8574-6b083743d843", AttackEffects.flipBonus(30, 1));
        // Eevee_125 "Vee-Search" 0
        reg(r, "453cdfdf-f611-53c5-8534-4683d05d7625", searchToHand(Swsh7Attacks::isPokemonV, 3, 0, true, ""));
        // Eiscue_47 "Blockface" 70
        reg(r, "0f415fc3-ce8f-546e-968c-1bd18cbf77fb", protect(new Passives.PreventFromBasic()));
        // Eldegoss_16 "Cotton Guard" 30
        reg(r, "75e0c586-3fcd-5195-8063-58b941a987c2", protect(Passives.Shield.reduce(30)));
        // Emolga_57 "Thunder Shock" 30
        reg(r, "2112b059-fe9e-5167-a780-ff47f77ccef4", AttackEffects.condition(true, 1, 1, PARALYZED));
        // Entei_19 "Angry Fang" 10
        reg(r, "b4ab5cb1-194c-55b0-9efe-a008f75ef639", AttackEffects.damagePer(singleStrikeBenchCounters(), 10, 0));
        // Entei_19 "Heat Tackle" 120
        reg(r, "94412b51-6d1b-5886-9edd-874469ac106e", AttackEffects.recoil(30));
        // EspeonVMAX_65 "Max Mindstorm" 60
        reg(r, "cdf86733-7476-5a2a-9486-f6ae142af4ed", AttackEffects.damagePer(Counters.countEnergy("opponent"), 60, 0));
        // EspeonV_179 "Zen Shot" 0
        reg(r, "1f087b4f-4995-5d15-a97c-2db5dba0fb26", snipe(60, "pred", Swsh7Attacks::isPokemonV, 1, false, "Choose 1 of your opponent's Pokémon V"));
        // EspeonV_180 "Zen Shot" 0
        reg(r, "aec807d2-bc4a-5281-84c5-fd09cd22b690", snipe(60, "pred", Swsh7Attacks::isPokemonV, 1, false, "Choose 1 of your opponent's Pokémon V"));
        // EspeonV_64 "Zen Shot" 0
        reg(r, "6620676d-43e1-52aa-b71b-6b8278537074", snipe(60, "pred", Swsh7Attacks::isPokemonV, 1, false, "Choose 1 of your opponent's Pokémon V"));
        // Feebas_37 "Flail Around" 10
        reg(r, "a27163a8-c1b9-522f-a4a7-9ee683857811", AttackEffects.flipPerHeads(3, 10));
        // Flabb_71 "Hypnotic Gaze" 0
        reg(r, "310612a6-9ae9-55bc-b310-9fd637a10804", AttackEffects.condition(false, 0, 0, ASLEEP));
        // Flapple_120 "Acidic Mucus" 50
        reg(r, "c837c27b-58c1-5915-aff1-5359b2ab7026", AttackEffects.damagePer(countInPlay("opponent", Swsh7Attacks::hasAbility), 50, 0));
        // Flapple_120 "Fighting Tackle" 80
        reg(r, "c72b17a7-a8c6-5838-83d0-b8331ab57ce5", AttackEffects.bonusIf(Counters.defenderIsV(), 80, null, false));
        // FlareonVMAX_18 "Max Detonate" 100
        reg(r, "c12cfb07-73d4-547d-bdb2-336008050b8c", millScaledDamage(5, 100, CardEntity::isEnergy));
        // FlareonV_169 "Flaming Breath" 20
        reg(r, "f5d2213f-682c-52c4-a921-fcd985f50d35", searchAttachEnergyToSelf(e -> e.isEnergy() && Counters.energyProvidesType(e, FIRE), 1));
        // FlareonV_169 "Scorching Column" 120
        reg(r, "61f0f760-4f0a-5f6a-b941-50052ede9311", AttackEffects.condition(false, 0, 0, BURNED));
        // Fletchinder_139 "Quick Attack" 20
        reg(r, "e47a67de-29cc-5047-bbdc-83c79b61dab1", AttackEffects.flipBonus(20, 1));
        // Fletchling_138 "Tailwind Draw" 0
        reg(r, "c2e06c83-1d1d-500a-8376-b5ec94bcc26e", tailwindDraw());
        // Fletchling_138 "Surprise Attack" 20
        reg(r, "7bca326d-4394-52e1-87b1-bf9da202c377", AttackEffects.flipOrNothing(1));
        // Floette_72 "Double Spin" 50
        reg(r, "a581d3d2-d66a-574a-ba6e-e526b79aaa02", AttackEffects.flipPerHeads(2, 50));
        // Florges_73 "Wonder Shine" 110
        reg(r, "0ce56211-cdd5-52e3-903a-eb0f6bf1be59", AttackEffects.condition(false, 0, 0, CONFUSED));
        // Froslass_226 "Crystal Breath" 90
        reg(r, "a3b1a177-2d7e-56a4-820e-5aa84bf62ec9", lockSelf());
        // GalarianArticuno_63 "Psylaser" 0
        reg(r, "6248cc1f-2b55-5924-a137-4b26e1098eee", psylaser());
        // GalarianMoltres_93 "Fiery Wrath" 20
        reg(r, "63558641-5ccb-514e-b237-140ac8cd0404", AttackEffects.damagePer(Counters.countPrizesTaken("opponent"), 50, 20));
        // GalarianZapdos_82 "Zapper Kick" 70
        reg(r, "ac45da61-c340-5ba4-aef1-df405fab2ec4", zapperKick());
        // GarbodorVMAX_101 "G-Max Malodor" 120
        reg(r, "e6b3f350-17fe-5384-9b8a-d30b97e0af9b", AttackEffects.conditionAttack(ConditionOptions.of(POISONED).withNoRetreat()));
        // GarbodorVMAX_216 "G-Max Malodor" 120
        reg(r, "e74d8ed8-4a9a-5b26-b0fc-c20db853e833", AttackEffects.conditionAttack(ConditionOptions.of(POISONED).withNoRetreat()));
        // GarbodorV_100 "Trash Stench" 40
        reg(r, "a7624809-6192-567f-bfe8-b114931983ba", AttackEffects.conditionAttack(ConditionOptions.of(POISONED).withNoRetreat()));
        // GarbodorV_190 "Trash Stench" 40
        reg(r, "36f605c5-2340-5206-b9e1-d99f23c6bba8", AttackEffects.conditionAttack(ConditionOptions.of(POISONED).withNoRetreat()));
        // Gigalith_88 "Guard Press" 50
        reg(r, "dabb7755-de7b-57bb-845c-01481d922108", protect(Passives.Shield.reduce(50)));
        // Gigalith_88 "Pressure Shot" 180
        reg(r, "7bb92d82-e127-527e-867d-cf95c2a35a4f", pressureShot());
        // GlaceonVMAX_208 "Max Icicle" 150
        reg(r, "c5aa786c-240b-5116-9cc3-cbae229a56fe", snipe(30, "bench", null, 1, true, null));
        // GlaceonVMAX_209 "Max Icicle" 150
        reg(r, "a33cfbf6-1d74-51ba-be79-90a159cf290a", snipe(30, "bench", null, 1, true, null));
        // GlaceonVMAX_41 "Max Icicle" 150
        reg(r, "c40ed7f6-f2b2-59d4-a35f-6bfeba5ccb82", snipe(30, "bench", null, 1, true, null));
        // GlaceonV_174 "Frozen Awakening" 0
        reg(r, "92d180e9-2901-53bc-87f2-d378628218dc", frozenAwakening());
        // GlaceonV_174 "Heavy Snow" 120
        reg(r, "0053b98c-4656-5e6c-b865-3607acf64b65", discardStadiumAfter());
        // GlaceonV_175 "Frozen Awakening" 0
        reg(r, "b1d51d53-a402-5d4d-95a0-c89cc4641076", frozenAwakening());
        // GlaceonV_175 "Heavy Snow" 120
        reg(r, "ab17eaf5-ae41-5de2-9774-eee05f95bd2e", discardStadiumAfter());
        // GlaceonV_40 "Frozen Awakening" 0
        reg(r, "c53bff4e-f466-5ad0-9d63-838c386b4145", frozenAwakening());
        // GlaceonV_40 "Heavy Snow" 120
        reg(r, "4cd4af2c-f106-53ad-9abe-395f7fb82016", discardStadiumAfter());
        // Golduck_25 "Psybeam" 20
        reg(r, "7586086e-c6c9-5856-8f86-edee543f31ea", AttackEffects.condition(false, 0, 0, CONFUSED));
        // GolurkV_181 "Rewind Beam" 180
        reg(r, "59f3a96f-6384-5b45-85b1-f35efe8f9570", rewindBeam());
        // GolurkV_182 "Rewind Beam" 180
        reg(r, "45a429eb-5d94-5090-ac62-cea3d12eb5dd", rewindBeam());
        // GolurkV_70 "Rewind Beam" 180
        reg(r, "da2bdced-7ad1-5faf-96f9-e127002725d3", rewindBeam());
        // Gossifleur_15 "Blot" 10
        reg(r, "7368ba3f-45ce-55e9-8972-2e98fc6eb990", AttackEffects.healSelf(10));
        // Gourgeist_77 "Pandemonium" 60
        reg(r, "792ae923-3fa3-59f0-950e-d6d42eeda9cd", pandemonium());
        // GyaradosVMAX_207 "Hyper Beam" 120
        reg(r, "0c3bf0a7-ca05-5f6d-b949-1d7a58f62586", AttackEffects.discardOpponentEnergy(1, false));
        // GyaradosVMAX_29 "Hyper Beam" 120
        reg(r, "988c962d-bf5b-547c-b9ce-ac1c988bfe79", AttackEffects.discardOpponentEnergy(1, false));
        // GyaradosV_171 "Get Angry" 20
        reg(r, "650b76e2-cdcc-58f5-8e99-941396d2b843", AttackEffects.damagePer(Counters.damageCountersOn("self"), 20, 0));
        // GyaradosV_28 "Get Angry" 20
        reg(r, "cbc356f7-bf69-5635-9c3c-24a7cc3a5734", AttackEffects.damagePer(Counters.damageCountersOn("self"), 20, 0));
        // Herdier_134 "Take Down" 80
        reg(r, "540c0905-a164-516a-a2a5-bae23ddfe8e7", AttackEffects.recoil(20));
        // Hippowdon_85 "Sand Press" 220
        reg(r, "5aba685f-e65e-5d8c-a186-f6f98a33d58b", AttackEffects.selfEnergyDiscard(2, false, null));
        // Hitmonchan_81 "Clean Hit" 20
        reg(r, "59403f95-c70b-517b-806f-f749986091c2", AttackEffects.bonusIf(activeIs(Swsh7Attacks::isEvolution), 50, 20, false));
        // Hitmonchan_81 "Bullet Straight Punch" 40
        reg(r, "522cbae4-6304-5cca-8889-60c0a8a8307d", ignoringResistance());
        // Hoppip_2 "Continuous Spin" 20
        reg(r, "ca477727-2d28-5abc-bda9-f9fd70554a74", AttackEffects.flipUntilTails(0, 20));
        // Hydreigon_115 "Dragon Counter" 20
        reg(r, "ed55e5db-ccaa-585f-b85d-6893045a7349", AttackEffects.damagePer(ctx -> ctx.ops.turnState().prizesTakenLastTurn.getOrDefault(ctx.opponentId(), 0), 100, 20));
        // Hypno_62 "Hypnosis" 0
        reg(r, "3f48ed89-f688-5c12-b46a-a4ef4bbaf8b5", AttackEffects.condition(false, 0, 0, ASLEEP));
        // Hypno_62 "Wake-Up Slap" 30
        reg(r, "5fe6699c-4f4a-50f8-b186-931cf6d9d075", wakeUpSlap());
        // JolteonVMAX_51 "Max Thunder Rumble" 100
        reg(r, "2edd8448-25b9-536e-953f-52af6ec51f24", maxThunderRumble());
        // JolteonV_177 "Thunder Spear" 0
        reg(r, "4b002dcc-cf05-55e0-bc7c-286f362726bf", snipe(20, "any", null, 1, false, null));
        // JolteonV_177 "Pin Missile" 60
        reg(r, "194a7b83-c8f0-52ed-9ab0-ed8ba8f70a94", AttackEffects.flipPerHeads(4, 60));
        // Kyurem_116 "Extreme Freeze" 60
        reg(r, "f5f27c03-68a3-5a2d-9c18-ad38b1fe6aaf", extremeFreeze());
        // Lanturn_53 "Blinding Beam" 40
        reg(r, "1c6af4fd-1fe7-56fe-b2aa-4dd2bf195666", smokescreen());
        // LeafeonVMAX_204 "Grass Knot" 60
        reg(r, "e49f0304-637f-5cc7-b43c-225324c36060", AttackEffects.damagePer(Counters.defenderPrintedRetreatCost(), 60, 0));
        // LeafeonVMAX_204 "Max Leaf" 170
        reg(r, "de6bb038-22e0-54aa-a4c5-b0b94867ef6d", AttackEffects.healSelf(30));
        // LeafeonVMAX_205 "Grass Knot" 60
        reg(r, "af453f6c-1aec-5144-8758-1bc60de4ae83", AttackEffects.damagePer(Counters.defenderPrintedRetreatCost(), 60, 0));
        // LeafeonVMAX_205 "Max Leaf" 170
        reg(r, "730b97a6-98bf-58e3-bd5f-bffd1f9c55a1", AttackEffects.healSelf(30));
        // LeafeonVMAX_8 "Grass Knot" 60
        reg(r, "392e5674-6498-5f5b-b017-615783afa44e", AttackEffects.damagePer(Counters.defenderPrintedRetreatCost(), 60, 0));
        // LeafeonVMAX_8 "Max Leaf" 170
        reg(r, "ab74e0b8-07d6-5b28-8445-b71ba35d10c5", AttackEffects.healSelf(30));
        // LeafeonV_166 "Leaf Blade" 90
        reg(r, "d94dcf6f-ada9-5e82-b5a0-a5c24043af83", AttackEffects.flipBonus(60, 1));
        // LeafeonV_167 "Leaf Blade" 90
        reg(r, "6e4eba47-69c6-50ec-8e72-e5b2bf5b164e", AttackEffects.flipBonus(60, 1));
        // LeafeonV_7 "Leaf Blade" 90
        reg(r, "235ff168-8e72-5e6f-9594-6bd6527afa77", AttackEffects.flipBonus(60, 1));
        // Lilligant_10 "Dizzying Flower" 70
        reg(r, "fad56789-509f-5cab-98bb-37af81480732", flipConditionElse(ASLEEP, CONFUSED));
        // Lillipup_133 "Lead" 0
        reg(r, "29630126-bd6a-560d-b54a-c52f860f24e2", searchToHand(Swsh7Attacks::isSupporter, 1, 0, true, "Choose a Supporter card."));
        // Lotad_32 "Call for Family" 0
        reg(r, "c2fb66d0-df71-50eb-92e1-5970a7cdb64a", searchToBench(Board::isBasicPokemon, 2));
        // Luvdisc_39 "Synchrodraw" 0
        reg(r, "33f3856b-d51a-58d2-9387-05c5d177623f", synchrodraw());
        // LycanrocVMAX_213 "Hunting Claw" 0
        reg(r, "0a3d4dff-39b8-5b49-b68e-5cb74352b9c6", huntingClaw());
        // LycanrocVMAX_213 "Max Edge" 190
        reg(r, "6601da77-e972-5949-933f-6bac1b0a3bc9", snipe(30, "bench", null, 1, true, null));
        // LycanrocVMAX_92 "Hunting Claw" 0
        reg(r, "35d274be-5a9c-5136-817d-838adfb499e6", huntingClaw());
        // LycanrocVMAX_92 "Max Edge" 190
        reg(r, "47487da3-02d6-575e-8b8a-50eebf7139a1", snipe(30, "bench", null, 1, true, null));
        // LycanrocV_187 "Crashing Fangs" 200
        reg(r, "ce2bcabf-dfcd-567b-be6a-3b7a410d2922", lockSelf());
        // LycanrocV_91 "Crashing Fangs" 200
        reg(r, "ab39259a-ad86-5bab-8dd5-00d5f1b713d3", lockSelf());
        // Marshadow_80 "Rapid Hunt" 0
        reg(r, "b66b3b43-72ee-501e-b9f7-e70f9edfa3d4", searchToHand(c -> c.isPokemon() && c.hasSubtype("Rapid Strike"), 2, 0, true, "Choose up to 2 Rapid Strike cards to put into your hand."));
        // Marshadow_80 "Shadow Flicker" 10
        reg(r, "5350f7c2-f0f4-5b58-a81c-c19a1657a415", shadowFlicker());
        // MedichamV_185 "Yoga Loop" 0
        regIf(r, "0a77439c-b594-562e-bdd4-35ee872da60c", yogaLoop(), Swsh7Attacks::yogaLoopCondition);
        // MedichamV_185 "Smash Uppercut" 100
        reg(r, "86680214-b7c8-52a0-8633-a2389e4f6955", ignoringResistance());
        // MedichamV_186 "Yoga Loop" 0
        regIf(r, "5651c811-0e00-5e75-8fa3-8730ab842de7", yogaLoop(), Swsh7Attacks::yogaLoopCondition);
        // MedichamV_186 "Smash Uppercut" 100
        reg(r, "9d399072-0ee6-5b97-8bab-3acc2c5d97c5", ignoringResistance());
        // MedichamV_83 "Yoga Loop" 0
        regIf(r, "6d5bcc1e-1c4e-5129-866c-5a6322a0b24a", yogaLoop(), Swsh7Attacks::yogaLoopCondition);
        // MedichamV_83 "Smash Uppercut" 100
        reg(r, "f9fb5a9c-781d-57a3-8d3c-a30e9b04061d", ignoringResistance());
        // Milotic_38 "Double Smash" 70
        reg(r, "278820ed-7303-5077-8515-840eb668ab27", AttackEffects.flipPerHeads(2, 70));
        // NoivernV_117 "Boomburst" 0
        reg(r, "a78b4e36-4ad5-59ab-b19c-763d4245208e", damageAllOpponents(20));
        // NoivernV_117 "Synchro Loud" 60
        reg(r, "753b45de-9f38-5dcb-956b-54b918e77fa2", AttackEffects.bonusIf(Swsh7Attacks::sameHandSize, 120, null, false));
        // NoivernV_195 "Boomburst" 0
        reg(r, "08b32597-46f0-5885-8773-210feca18e4e", damageAllOpponents(20));
        // NoivernV_195 "Synchro Loud" 60
        reg(r, "afa2be2a-8ca8-5ec8-946d-ed9fdb717121", AttackEffects.bonusIf(Swsh7Attacks::sameHandSize, 120, null, false));
        // NoivernV_196 "Boomburst" 0
        reg(r, "8acec190-4e02-5b2e-acd4-ef3382bea4a1", damageAllOpponents(20));
        // NoivernV_196 "Synchro Loud" 60
        reg(r, "564717cb-6a54-5989-a327-141f44d8cfa4", AttackEffects.bonusIf(Swsh7Attacks::sameHandSize, 120, null, false));
        // Nuzleaf_96 "Fake Out" 20
        reg(r, "404ad546-81a6-5964-ae56-e0d129c72d4b", AttackEffects.condition(true, 1, 1, PARALYZED));
        // Pikachu_49 "Energize" 0
        reg(r, "8be5c92b-1b9e-5e29-83ac-803e6a2d9c8d", attachFromDiscardToSelf(e -> e.isEnergy() && Counters.energyProvidesType(e, LIGHTNING), 1));
        // Pyroar_23 "Rip Claw" 70
        reg(r, "ccd7a21f-a9e7-5430-9d5d-977ffd8bd86e", AttackEffects.discardOpponentEnergy(1, false));
        // Raichu_50 "Big Sparking" 0
        reg(r, "3ccd6593-1039-5ac0-af3b-0a9ea92b1fd3", bigSparking());
        // Raichu_50 "Thunderbolt" 180
        reg(r, "e77da364-7b71-5c47-980f-8bdb3dae3557", AttackEffects.selfEnergyDiscard(0, true, null));
        // RayquazaVMAX_111 "Max Burst" 20
        reg(r, "c64c6480-234d-5b2a-a227-3402d034c4be", maxBurst());
        // RayquazaVMAX_217 "Max Burst" 20
        reg(r, "e3e0b776-4bf5-5509-ac30-6bed5bfda44c", maxBurst());
        // RayquazaVMAX_218 "Max Burst" 20
        reg(r, "125a32e4-4e21-5214-bfe5-58fdf468873c", maxBurst());
        // RayquazaV_110 "Dragon Pulse" 40
        reg(r, "72909b0b-ffbb-5e79-8cae-7b61769f8022", AttackEffects.mill(2, false));
        // RayquazaV_110 "Spiral Burst" 20
        reg(r, "bece1030-7583-5c39-ab0c-5149aecd0831", spiralBurst());
        // RayquazaV_193 "Dragon Pulse" 40
        reg(r, "e8cdfd7b-6833-5e91-a8d5-318104504e15", AttackEffects.mill(2, false));
        // RayquazaV_193 "Spiral Burst" 20
        reg(r, "690f5ed7-e351-5e64-814f-476508e4eeaa", spiralBurst());
        // RayquazaV_194 "Dragon Pulse" 40
        reg(r, "f49c62b1-12aa-5ac0-897c-1b34f6efe45d", AttackEffects.mill(2, false));
        // RayquazaV_194 "Spiral Burst" 20
        reg(r, "dc914c7e-2f01-5a92-8cee-e08d03741cf2", spiralBurst());
        // Regidrago_124 "Dragon Energy" 240
        reg(r, "350b231d-42bc-501a-bd26-772857008ba7", dragonEnergy());
        // Regieleki_60 "Teraspark" 120
        reg(r, "a2246e41-9649-5200-b6c5-104eb748666e", teraspark());
        // Ribombee_79 "Tricky Steps" 30
        reg(r, "a3887c5a-6c5c-56de-b6fb-88936c64f800", trickySteps());
        // Rufflet_136 "Whirlwind" 10
        reg(r, "b16037cc-41ac-5451-9c80-219e9c1b74af", gust(true));
        // Sableye_67 "Go and Collect" 0
        reg(r, "023a24dc-2ddf-539d-852a-dfb7b15e931f", searchToHand(CardEntity::isTrainer, 1, 0, true, "Choose a Trainer card."));
        // Sableye_67 "Corner" 40
        reg(r, "08402f88-3e3b-5ed3-bf5d-210e29bb5b49", retreatLockAfter());
        // Salamence_109 "Fierce Dragon" 100
        reg(r, "3afa4470-3655-54b0-a35d-194048bc99fd", AttackEffects.bonusIf(Counters.hasDamage("defender"), 120, null, false));
        // Scrafty_99 "Shakedown" 90
        reg(r, "0b2b7e3c-d6d8-5460-8d83-0a735b45a894", discardRandomOpponentCard());
        // Scraggy_98 "Hard Head" 10
        reg(r, "5a4ffbcf-80b1-5526-84a4-8236e13fb3c8", protect(Passives.Shield.reduce(10)));
        // Seedot_5 "Astonish" 10
        reg(r, "ec6935f3-a199-5755-ad44-6dc3c6ba5ca7", astonish());
        // Seismitoad_90 "Shaky Wave" 60
        reg(r, "1cdde1d8-4c29-5ad3-b823-6dc6e7f802f3", shakyWave());
        // Sharpedo_36 "Taunt" 0
        reg(r, "fd4a4e7f-c36b-5750-b84c-6c6034313e10", gust(false));
        // Sharpedo_36 "Jet Bite" 120
        reg(r, "b6d69282-47bd-5c6c-b4b4-1d2903bdf1bb", lockSelf());
        // Shelgon_108 "Hard Roll" 50
        reg(r, "a2e91691-b3d7-5b7b-8b4e-0f083430dbf3", flipProtection(Passives.Shield.prevent(true)));
        // Shiftry_97 "Shiftadieu" 0
        reg(r, "44e7abc4-d32d-5ea9-908e-edc4e585c071", shiftadieu());
        // Shiftry_97 "Nipping Cyclone" 130
        reg(r, "07f10b0e-9cfa-5b17-83da-e512b66d9b31", discardRandomOpponentCard());
        // Slaking_131 "Rout" 120
        regIf(r, "f329ae08-281f-5c64-b196-8bc34fcf744b", AttackEffects.damagePer(Counters.countBench("opponent"), 30, 120), Swsh7Attacks::noStadiumInPlay);
        // Slakoth_129 "Smack 'n' Slack" 30
        reg(r, "b12ce9b1-71c0-52c6-a96a-c37c7e15f334", AttackEffects.conditionAttack(new ConditionOptions(false, 1, 1, List.of(), List.of(), List.of(ASLEEP), false, 1)));
        // Smeargle_128 "Live Painting" 30
        reg(r, "0b0e6db8-f1f8-506d-b34e-518d94daa3d9", livePainting());
        // Stoutland_135 "Knock Away" 120
        reg(r, "148075dd-dc8f-547d-8cfd-b46d547405f8", AttackEffects.flipBonus(100, 1));
        // SuicuneV_173 "Blizzard Rondo" 20
        reg(r, "de974951-e5de-52a3-a8a0-d5305f42c216", AttackEffects.damagePer(Counters.countBench("both"), 20, 20));
        // SuicuneV_31 "Blizzard Rondo" 20
        reg(r, "a37dbaa3-3cef-5af6-8327-8866806a6635", AttackEffects.damagePer(Counters.countBench("both"), 20, 20));
        // Swablu_132 "Surprise Attack" 30
        reg(r, "984aa610-5233-5d6c-bc16-5b53f190f844", AttackEffects.flipOrNothing(1));
        // Swoobat_69 "Synchro Woofer" 30
        reg(r, "3d94ce33-a6a6-50fc-b4fe-96950ba26de7", AttackEffects.bonusIf(Swsh7Attacks::sameHandSize, 80, null, false));
        // SylveonVMAX_211 "Precious Touch" 0
        reg(r, "126f0ca2-9bf9-570f-9d3e-26ef71df4d0e", preciousTouch());
        // SylveonVMAX_211 "Max Harmony" 70
        reg(r, "01632ffe-5117-5363-88d0-87034349e0ef", AttackEffects.damagePer(Swsh7Attacks::distinctBenchTypes, 30, 70));
        // SylveonVMAX_212 "Precious Touch" 0
        reg(r, "84103f5a-11e5-5af8-be67-c19ade91e53d", preciousTouch());
        // SylveonVMAX_212 "Max Harmony" 70
        reg(r, "813e02f6-ab86-5f47-9b25-37e84e793053", AttackEffects.damagePer(Swsh7Attacks::distinctBenchTypes, 30, 70));
        // SylveonVMAX_75 "Precious Touch" 0
        reg(r, "68bb9cb2-3b12-5e16-83d2-c007f5a45404", preciousTouch());
        // SylveonVMAX_75 "Max Harmony" 70
        reg(r, "1b2a7c22-2ab5-5005-88f4-ccdedd2b0d6d", AttackEffects.damagePer(Swsh7Attacks::distinctBenchTypes, 30, 70));
        // Talonflame_140 "Clutch" 40
        reg(r, "925bb90d-ee63-5ca3-9192-b4e3c6b11c77", retreatLockAfter());
        // Talonflame_140 "Nitro Dive" 80
        reg(r, "4c72de6b-1a24-5a05-9f1a-72a0537e4f5a", AttackEffects.bonusIf(ctx -> Counters.countEnergy("self", FIRE, false).count(ctx) > 0, 80, null, false));
        // Tentacruel_27 "Poisonous Prison" 100
        reg(r, "0e7e51af-11b6-5474-83d8-0b80672480c0", AttackEffects.conditionAttack(ConditionOptions.of(POISONED).withNoRetreat()));
        // TrevenantVMAX_14 "Missing in the Forest" 40
        reg(r, "187fe70f-0c08-5333-aa2e-f916dd5713f2", AttackEffects.damagePer(countDiscard("opponent", Swsh7Attacks::isSupporter), 40, 0));
        // TrevenantVMAX_206 "Missing in the Forest" 40
        reg(r, "2a112b07-64b8-5f5e-9320-ebff804603a4", AttackEffects.damagePer(countDiscard("opponent", Swsh7Attacks::isSupporter), 40, 0));
        // TrevenantV_13 "Absorb Life" 30
        reg(r, "96648b79-cac1-5fa2-9061-c7f0252f5907", AttackEffects.healSelf(30));
        // TrevenantV_13 "Shadow Claw" 120
        reg(r, "4514dbc0-f8f5-5d5c-9833-f8c7f62e6f5c", discardRandomOpponentCard());
        // TrevenantV_168 "Absorb Life" 30
        reg(r, "97ae3f60-53ff-59f9-b89a-4f6d2e06790f", AttackEffects.healSelf(30));
        // TrevenantV_168 "Shadow Claw" 120
        reg(r, "913cad47-03a9-56e5-a2e6-b67eebf33730", discardRandomOpponentCard());
        // Tropius_6 "Rally Back" 30
        reg(r, "3db7aed4-6df1-5122-9fc2-caabb295d2c8", AttackEffects.bonusIf(ctx -> ctx.kosSufferedLastTurn(ctx.playerId) > 0, 90, null, false));
        // UmbreonV_188 "Mean Look" 30
        reg(r, "0950ca33-5c29-530b-b9f3-62e96f7ae746", retreatLockAfter());
        // UmbreonV_188 "Moonlight Blade" 80
        reg(r, "914d60fe-e0d8-5067-977c-0c83c3f334da", AttackEffects.bonusIf(Counters.hasDamage("self"), 80, null, false));
        // UmbreonV_189 "Mean Look" 30
        reg(r, "12f9c4b4-4423-5bdc-8b12-cbf3908cccba", retreatLockAfter());
        // UmbreonV_189 "Moonlight Blade" 80
        reg(r, "16058e54-3d1a-5b33-8cd7-0bee58f93b6b", AttackEffects.bonusIf(Counters.hasDamage("self"), 80, null, false));
        // UmbreonV_94 "Mean Look" 30
        reg(r, "4be10e0c-5b7d-521c-bfbb-1b2e0141c6ae", retreatLockAfter());
        // UmbreonV_94 "Moonlight Blade" 80
        reg(r, "c0aa4b8f-b5d2-5e03-8bfe-8be7f3f5cac9", AttackEffects.bonusIf(Counters.hasDamage("self"), 80, null, false));
        // VaporeonVMAX_30 "Bubble Pod" 0
        reg(r, "5c12589a-2759-5286-9190-649e6948f7c5", bubblePod());
        // VaporeonVMAX_30 "Max Torrent" 100
        reg(r, "ceef7274-7f6e-520c-b390-730838474631", AttackEffects.bonusIf(Counters.hasDamage("defender"), 100, null, false));
        // VaporeonV_172 "Triple Draw" 0
        reg(r, "ef5630aa-d803-58aa-949f-be695008a75a", AttackEffects.drawAttack(3));
        // VaporeonV_172 "Splash Jump" 90
        reg(r, "bec13528-84af-5b64-ba9c-c73f7eb0ba28", switchSelf());
        // Victini_20 "Victory Dive" 30
        reg(r, "579963e4-9484-5df4-be0b-748d55526694", searchToHand(null, 2, 0, false, ""));
        // Vigoroth_130 "Shatter" 20
        reg(r, "b6da3c2a-470c-50ea-a0f1-76de8c0d2b08", discardStadiumAfter());
        // VolcaronaV_170 "Surging Flames" 20
        reg(r, "1a07bbbe-1445-516f-9018-9983529b05ee", surgingFlames());
        // VolcaronaV_170 "Fire Blast" 160
        reg(r, "f97e90a1-7ffb-508a-9cad-f1030404c4fa", AttackEffects.selfEnergyDiscard(1, false, null));
        // VolcaronaV_21 "Surging Flames" 20
        reg(r, "3049e8e3-b95a-5384-820d-367269fdf41e", surgingFlames());
        // VolcaronaV_21 "Fire Blast" 160
        reg(r, "94fc261a-cd10-5d23-93af-96ae61577bab", AttackEffects.selfEnergyDiscard(1, false, null));
        // Wishiwashi_46 "Schooling Shot" 30
        reg(r, "0de1e77c-6cb9-5eb9-a9e5-4edc9208e393", AttackEffects.damagePer(ctx -> (int) ctx.attachedEnergies(ctx.source).stream().filter(Swsh7Attacks::isBasicEnergy).count(), 30, 30));
        // Wobbuffet_66 "Mirror Pain" 0
        reg(r, "7d7607e6-a643-5b9b-9252-7da68ae4d2bd", mirrorPain());
        // Woobat_68 "Collect" 0
        reg(r, "9da4c9fc-f347-5f3b-8168-74efcb1ac6d8", AttackEffects.drawAttack(1));
        // Zygarde_118 "Judgment Surge" 0
        reg(r, "aa0dfc64-9f8c-56f8-b22b-7d72a885b9f7", judgmentSurge());
        registerGranted(r);
        return r;
    }

    // ---- predicates (Python session/effects.py and card_effects predicates) -------------------------------------

    /** Python {@code is_evolution_pokemon}: not Basic, LEGEND, V-UNION or Restored. */
    static boolean isEvolution(CardEntity c) {
        if (c == null || !c.isPokemon()) return false;
        int stage = c.stage();
        return stage != 0 && stage != 5 && stage != 8 && stage != 3;
    }

    /** Python {@code is_pokemon_v}: V, VSTAR, VMAX or V-UNION. */
    static boolean isPokemonV(CardEntity c) {
        return c != null && c.isPokemon()
                && (c.hasSubtype("V") || c.hasSubtype("VSTAR") || c.hasSubtype("VMAX") || c.hasSubtype("V-UNION"));
    }

    static boolean isGx(CardEntity c) {
        return c != null && c.hasSubtype("GX");
    }

    /** Python {@code is_basic_energy_card}. */
    static boolean isBasicEnergy(CardEntity c) {
        return c != null && c.isEnergy() && !Boolean.TRUE.equals(c.get(Attr.IS_SPECIAL_ENERGY));
    }

    static boolean isSpecialEnergy(CardEntity c) {
        return c != null && Boolean.TRUE.equals(c.get(Attr.IS_SPECIAL_ENERGY));
    }

    static boolean isSupporter(CardEntity c) {
        return c != null && c.isTrainer() && c.trainerType() == Attr.TT_SUPPORTER;
    }

    /** The printed types attribute contains {@code type} (the scripts' {@code _is_<type>_energy} / Pokemon tests). */
    static boolean printedType(CardEntity c, int type) {
        return c != null && c.intList(Attr.POKEMON_TYPES).contains(type);
    }

    /** Flapple's {@code _has_ability}: any PIE row of type PokeAbility or PokePower. */
    static boolean hasAbility(CardEntity p) {
        for (var row : p.pieAbilities()) {
            String t = row.path("abilityType").asText("");
            if (t.equals("PokeAbility") || t.equals("PokePower")) return true;
        }
        return false;
    }

    static boolean damaged(EffectContext ctx, CardEntity p) {
        return p.hp() < ctx.ops.maxHp(p);
    }

    static boolean anyDamaged(EffectContext ctx, List<CardEntity> pokemon) {
        for (CardEntity p : pokemon) if (damaged(ctx, p)) return true;
        return false;
    }

    static int counters(EffectContext ctx, CardEntity p) {
        return p == null ? 0 : Math.max(0, (ctx.ops.maxHp(p) - p.hp()) / 10);
    }

    /** Python {@code active_is(pred)}: the opponent's Active exists and matches. */
    static Counters.Condition activeIs(Predicate<CardEntity> pred) {
        return ctx -> ctx.defender() != null && pred.test(ctx.defender());
    }

    /** Python {@code count_in_play(side, pred)}. */
    static Counters.Counter countInPlay(String side, Predicate<CardEntity> pred) {
        return ctx -> (int) ctx.pokemonInPlay(side).stream().filter(p -> pred == null || pred.test(p)).count();
    }

    /** Python {@code count_discard(side, pred)}. */
    static Counters.Counter countDiscard(String side, Predicate<CardEntity> pred) {
        return ctx -> {
            List<String> piles = side.equals("both") ? List.of(ctx.playerId, ctx.opponentId()) : List.of(ctx.sideId(side));
            int n = 0;
            for (String pid : piles) for (CardEntity c : ctx.discardPile(pid)) if (pred == null || pred.test(c)) n++;
            return n;
        };
    }

    /** Entei's {@code _single_strike_bench_counters}. */
    static Counters.Counter singleStrikeBenchCounters() {
        return ctx -> {
            int total = 0;
            for (CardEntity p : ctx.bench("mine")) if (p.hasSubtype("Single Strike")) total += counters(ctx, p);
            return total;
        };
    }

    /** Noivern V's {@code _same_hand_size}. */
    static boolean sameHandSize(EffectContext ctx) {
        return ctx.handSize("mine") == ctx.handSize("opponent");
    }

    /** Sylveon VMAX's {@code _distinct_bench_types}. */
    static int distinctBenchTypes(EffectContext ctx) {
        Set<Integer> types = new HashSet<>();
        for (CardEntity p : ctx.bench("mine")) types.addAll(p.intList(Attr.POKEMON_TYPES));
        return types.size();
    }

    static boolean goingSecondFirstTurn(EffectContext ctx) {
        return !ctx.playerId.equals(ctx.ops.firstPlayerId()) && ctx.ops.turn().turnNumber() == 2;
    }

    // ---- play conditions --------------------------------------------------------------------------------------

    /** Python {@code yoga_loop_condition}: unusable if any of your Pokemon used Yoga Loop during your last turn. */
    static boolean yogaLoopCondition(Board board, TurnStateView turn, String playerId, CardEntity card) {
        if (!(turn instanceof TurnState ts)) return true;
        List<String> prev = ts.attackTitlesPrevTurnByPlayer.get(playerId);
        return prev == null || !prev.contains("Yoga Loop");
    }

    /** Slaking's {@code _no_stadium_in_play}. */
    static boolean noStadiumInPlay(Board board, TurnStateView turn, String playerId, CardEntity card) {
        var area = board.globalArea("activeStadium");
        return area == null || area.children.isEmpty();
    }

    // ---- shared shapes (attacks_common / support_common / passives_common factories) ---------------------------

    /** Python {@code _deal_printed}: printed damage first when the attack has any. */
    static void dealPrinted(EffectContext ctx) {
        if (ctx.printedDamage > 0) ctx.dealDamage();
    }

    /** Python {@code lock_self_attack()}: printed damage, then every attack on the user locks for its next turn. */
    static AttackEffect lockSelf() {
        return ctx -> {
            ctx.dealDamage();
            ctx.lockAllAttacks(ctx.source);
        };
    }

    /** Printed damage, then "the Defending Pokemon can't attack during your opponent's next turn" when {@code cond}. */
    static AttackEffect lockDefenderIf(Counters.Condition cond) {
        return ctx -> {
            ctx.dealDamage();
            if (ctx.defender() != null && cond.test(ctx)) ctx.lockDefenderAttacks(null);
        };
    }

    /** Python {@code apply_protection} on the attacker through the opponent's next turn. */
    static void shieldSelf(EffectContext ctx, TempPassive shield) {
        if (ctx.source == null) return;
        ctx.addPassiveThroughOpponentsTurn(ctx.source, shield);
        if (!ctx.visualTargets.contains(ctx.source.entityId)) ctx.visualTargets.add(ctx.source.entityId);
    }

    /** Python {@code protect_next_turn}: printed damage, then shield the user during the opponent's next turn. */
    static AttackEffect protect(TempPassive shield) {
        return ctx -> {
            ctx.dealDamage();
            shieldSelf(ctx, shield);
        };
    }

    /** Python {@code flip_protection}: printed damage, then heads shields the user. */
    static AttackEffect flipProtection(TempPassive shield) {
        return ctx -> {
            ctx.dealDamage();
            List<Boolean> r = ctx.flipCoins(1, ctx.title);
            if (!r.isEmpty() && r.get(0)) shieldSelf(ctx, shield);
        };
    }

    /** Python {@code debuff_defender_attacks(n)}. */
    static AttackEffect debuffDefender(int amount) {
        return ctx -> {
            ctx.dealDamage();
            CardEntity d = ctx.defender();
            if (d != null && !ctx.effectsBlocked(d)) ctx.addPassiveThroughOpponentsTurn(d, new Passives.AttackDebuff(amount));
        };
    }

    /** Printed damage, then the Defending Pokemon can't retreat (Python {@code corner} / {@code mean_look} / {@code _clutch}). */
    static AttackEffect retreatLockAfter() {
        return ctx -> {
            ctx.dealDamage();
            ctx.lockRetreat(ctx.defender());
        };
    }

    /** Python {@code smokescreen_attack()}. */
    static AttackEffect smokescreen() {
        return ctx -> {
            ctx.dealDamage();
            CardEntity d = ctx.defender();
            if (d != null && !ctx.effectsBlocked(d)) ctx.requireAttackFlip(d);
        };
    }

    /** Printed damage that ignores every effect on the opponent's Active (Python {@code ignore_target_effects=True}). */
    static AttackEffect ignoringTargetEffects() {
        return ctx -> ctx.dealDamage(ctx.printedDamage, null, false, new DamageCalc.Options(false, false, true));
    }

    /** Printed damage that ignores Resistance (Python {@code ignore_resistance=True}). */
    static AttackEffect ignoringResistance() {
        return ctx -> ctx.dealDamage(ctx.printedDamage, null, false, new DamageCalc.Options(false, true, false));
    }

    /**
     * Python {@code snipe_attack(amount, pool, count, also_base, prompt)}: pool "bench" (opponent's Bench), "any"
     * (all of the opponent's Pokemon) or "pred" (the opponent's Pokemon matching {@code pred}).
     */
    static AttackEffect snipe(int amount, String pool, Predicate<CardEntity> pred, int count, boolean alsoBase, String prompt) {
        return ctx -> {
            List<CardEntity> candidates = switch (pool) {
                case "bench" -> ctx.bench("opponent");
                case "any" -> ctx.pokemonInPlay("opponent");
                default -> ctx.pokemonInPlay("opponent").stream().filter(pred).toList();
            };
            List<CardEntity> picks = List.of();
            if (!candidates.isEmpty()) {
                if (candidates.size() <= count) {
                    picks = candidates;
                } else {
                    String text = prompt != null ? prompt : count == 1 ? "Choose a Pokémon to take " + amount + " damage"
                            : "Choose " + count + " Pokémon to take " + amount + " damage";
                    picks = ctx.chooseCards(candidates, count, null, text);
                }
            }
            if (alsoBase) ctx.dealDamage();
            for (CardEntity t : picks) ctx.dealDamage(amount, t, false);
        };
    }

    /** Python {@code damage_all_opponents(n)}: every Benched Pokemon, then the Active. */
    static AttackEffect damageAllOpponents(int amount) {
        return ctx -> {
            List<CardEntity> targets = new ArrayList<>(ctx.bench("opponent"));
            if (ctx.defender() != null) targets.add(ctx.defender());
            for (CardEntity t : targets) ctx.dealDamage(amount, t, false);
        };
    }

    /** Python {@code search_to_hand(pred, count, minimum, reveal, prompt)}. */
    static AttackEffect searchToHand(Predicate<CardEntity> pred, int count, int minimum, boolean reveal, String prompt) {
        return ctx -> {
            dealPrinted(ctx);
            List<CardEntity> picks = ctx.searchDeck(pred, count, minimum,
                    prompt == null || prompt.isEmpty() ? "Choose a card to put into your hand." : prompt);
            ctx.putInHand(picks, reveal);
            ctx.shuffleDeck(null);
        };
    }

    /** Python {@code search_to_bench(pred, count)}: capped by free Bench space; shuffle after. */
    static AttackEffect searchToBench(Predicate<CardEntity> pred, int count) {
        return ctx -> {
            dealPrinted(ctx);
            int space = ctx.ops.benchCapacity(ctx.playerId) - ctx.bench("mine").size();
            int take = Math.min(count, space);
            if (take > 0) {
                for (CardEntity c : ctx.searchDeck(pred, take, 0, "Choose a Pokémon to put onto your Bench.")) ctx.benchPokemon(c);
            }
            ctx.shuffleDeck(null);
        };
    }

    /** Python {@code search_attach_energy(pred, count, to_self=True)}. */
    static AttackEffect searchAttachEnergyToSelf(Predicate<CardEntity> pred, int count) {
        return ctx -> {
            dealPrinted(ctx);
            List<CardEntity> picks = ctx.searchDeck(pred, count, 0, "Choose up to " + count + " Energy card(s) to attach.");
            for (CardEntity e : picks) ctx.attachEnergy(e, ctx.source);
            ctx.shuffleDeck(null);
        };
    }

    /** Python {@code distribute_energy}: each card picks its own holder. */
    static void distributeEnergy(EffectContext ctx, List<CardEntity> cards, List<CardEntity> candidates) {
        for (CardEntity card : cards) {
            CardEntity target = ctx.choosePokemon(candidates, "Choose a Pokémon to attach the Energy to");
            if (target != null) ctx.attachEnergy(card, target);
        }
    }

    /** Python {@code look_top_attach_energy(n, pred)} with the default distribute and shuffle. */
    static AttackEffect lookTopAttachEnergy(int n, Predicate<CardEntity> pred) {
        return ctx -> {
            dealPrinted(ctx);
            List<CardEntity> top = ctx.deckTop(n, ctx.playerId);
            if (!top.isEmpty()) {
                List<CardEntity> matches = top.stream().filter(pred).toList();
                List<CardEntity> picks = ctx.chooseCardsDisplayed(matches, top, Math.max(matches.size(), 1), 0,
                        "Choose Energy cards to attach to your Pokémon.");
                List<CardEntity> candidates = ctx.pokemonInPlay("mine");
                if (!picks.isEmpty() && !candidates.isEmpty()) distributeEnergy(ctx, picks, candidates);
            }
            ctx.shuffleDeck(null);
        };
    }

    /** Python {@code attach_from_discard(pred, count, target='self')}. */
    static AttackEffect attachFromDiscardToSelf(Predicate<CardEntity> pred, int count) {
        return ctx -> {
            dealPrinted(ctx);
            List<CardEntity> cards = ctx.discardPile(ctx.playerId).stream().filter(pred).toList();
            if (cards.isEmpty()) return;
            List<CardEntity> picks = ctx.chooseCards(cards, count, 1, "Choose card(s) from your discard pile to attach");
            for (CardEntity e : picks) ctx.attachEnergy(e, ctx.source);
        };
    }

    /** Python {@code mill_scaled_damage(n, per, pred)}: discard your top n; per for each match. */
    static AttackEffect millScaledDamage(int n, int per, Predicate<CardEntity> pred) {
        return ctx -> {
            List<CardEntity> cards = ctx.deckTop(n, ctx.playerId);
            ctx.discardCards(cards);
            int matched = (int) cards.stream().filter(c -> pred == null || pred.test(c)).count();
            int amount = per * matched;
            if (amount > 0) ctx.dealDamage(amount, null, false);
        };
    }

    /** Python {@code gust_attack(opponent_chooses)}. */
    static AttackEffect gust(boolean opponentChooses) {
        return ctx -> {
            dealPrinted(ctx);
            CardEntity old = ctx.defender();
            List<CardEntity> bench = ctx.bench("opponent");
            if (old == null || bench.isEmpty() || ctx.effectsBlocked(old)) return;
            CardEntity target = opponentChooses
                    ? ctx.choosePokemonFor(ctx.opponentId(), bench, "Choose your new Active Pokémon")
                    : ctx.choosePokemon(bench, "Choose the opponent's new Active Pokémon");
            if (target != null) ctx.switchActive(ctx.opponentId(), target);
        };
    }

    /** Python {@code switch_self_attack()}. */
    static AttackEffect switchSelf() {
        return ctx -> {
            dealPrinted(ctx);
            List<CardEntity> bench = ctx.bench("mine");
            if (bench.isEmpty()) return;
            CardEntity target = ctx.choosePokemon(bench, "Choose your new Active Pokémon");
            if (target != null) ctx.switchActive(ctx.playerId, target);
        };
    }

    /** Printed damage, then discard a Stadium in play (Glaceon V Heavy Snow, Vigoroth Shatter). */
    static AttackEffect discardStadiumAfter() {
        return ctx -> {
            ctx.dealDamage();
            ctx.discardStadium();
        };
    }

    /** Printed damage, then discard a random card from the opponent's hand (Shakedown, Nipping Cyclone, Shadow Claw). */
    static AttackEffect discardRandomOpponentCard() {
        return ctx -> {
            ctx.dealDamage();
            ctx.discardRandomFromHand(ctx.opponentId(), 1);
        };
    }

    /** Lilligant's Dizzying Flower: flip; heads Asleep, tails Confused (Python {@code tails_conditions}). */
    static AttackEffect flipConditionElse(String heads, String tails) {
        return ctx -> {
            List<Boolean> r = ctx.flipCoins(1, ctx.title);
            boolean success = !r.isEmpty() && r.get(0);
            ctx.dealDamage();
            ctx.applySpecialCondition(ctx.defender(), success ? heads : tails);
        };
    }

    // ---- card-specific effects ---------------------------------------------------------------------------------

    /** Ampharos: you may discard 3 Lightning Energy for +120. */
    static AttackEffect electronCrush() {
        return ctx -> {
            int amount = 100;
            if (ctx.askYesNo("Discard 3 Lightning Energy from this Pokémon?")) {
                List<CardEntity> d = ctx.discardEnergyFrom(ctx.source, 3, e -> Counters.energyProvidesType(e, LIGHTNING), null,
                        "Discard 3 Lightning Energy");
                if (!d.isEmpty()) amount += 120;
            }
            ctx.dealDamage(amount, null, false);
        };
    }

    /** Appletun: 70 for each Special Energy attached to the opponent's Pokemon. */
    static AttackEffect thickMucus() {
        return ctx -> {
            int count = 0;
            for (CardEntity p : ctx.pokemonInPlay("opponent")) for (CardEntity e : ctx.attachedEnergies(p)) if (isSpecialEnergy(e)) count++;
            ctx.dealDamage(70 * count, null, false);
        };
    }

    /** Cresselia: search Psychic Energy (up to 3 going second on the first turn) and attach to 1 of your Pokemon. */
    static AttackEffect crescentGlow() {
        return ctx -> {
            int count = goingSecondFirstTurn(ctx) ? 3 : 1;
            List<CardEntity> picks = ctx.searchDeck(c -> c.isEnergy() && Counters.energyProvidesType(c, PSYCHIC), count, 0,
                    "Choose up to " + count + " Psychic Energy card(s) to attach.");
            if (!picks.isEmpty()) {
                List<CardEntity> candidates = ctx.pokemonInPlay("mine");
                CardEntity target = ctx.choosePokemon(candidates, "Choose a Pokémon to attach the Energy to");
                if (target != null) for (CardEntity e : picks) ctx.attachEnergy(e, target);
            }
            ctx.shuffleDeck(null);
        };
    }

    /** Dracozolt V: Energy can't be attached from hand to the Defending Pokemon next turn. */
    static AttackEffect primevalBeak() {
        return ctx -> {
            ctx.dealDamage();
            CardEntity d = ctx.defender();
            if (d != null && !ctx.effectsBlocked(d)) ctx.restrictAttachments(d);
        };
    }

    /** Dragonite V: 250, and 20 to each of your Benched Pokemon. */
    static AttackEffect dragonGale() {
        return ctx -> {
            ctx.dealDamage();
            for (CardEntity p : ctx.bench("mine")) ctx.dealDamage(20, p, false);
        };
    }

    /** Fletchling: draw 1, plus 3 more going second on your first turn. */
    static AttackEffect tailwindDraw() {
        return ctx -> {
            ctx.draw(1);
            if (goingSecondFirstTurn(ctx)) ctx.draw(3);
        };
    }

    /** Galarian Articuno: discard all Psychic Energy, then 120 to 1 of the opponent's Pokemon. */
    static AttackEffect psylaser() {
        return ctx -> {
            ctx.discardEnergyFrom(ctx.source, 99, e -> e.isEnergy() && printedType(e, PSYCHIC), null,
                    "Discard all Psychic Energy from Galarian Articuno");
            CardEntity target = ctx.choosePokemon(ctx.pokemonInPlay("opponent"),
                    "Choose 1 of your opponent's Pokémon to take 120 damage");
            if (target != null) ctx.dealDamage(120, target, false);
        };
    }

    /** Galarian Zapdos: you may discard all Energy; if you do, the opponent's Active is Paralyzed. */
    static AttackEffect zapperKick() {
        return ctx -> {
            ctx.dealDamage();
            if (!ctx.attachedEnergies(ctx.source).isEmpty() && ctx.askYesNo("Discard all Energy from this Pokémon?")) {
                ctx.discardEnergyFrom(ctx.source, 99, null, null, "Discard all Energy from Galarian Zapdos");
                ctx.applySpecialCondition(ctx.defender(), PARALYZED);
            }
        };
    }

    /** Gigalith: also 10 to itself for each damage counter on it. */
    static AttackEffect pressureShot() {
        return ctx -> {
            ctx.dealDamage();
            int n = counters(ctx, ctx.source);
            if (n > 0) ctx.dealDamage(n * 10, ctx.source, false);
        };
    }

    /** Glaceon V: search a card that evolves from this Pokemon and evolve it; shuffle. */
    static AttackEffect frozenAwakening() {
        return ctx -> {
            String logic = ctx.source.getString(Attr.EVOLUTION_LOGIC_NAME);
            List<CardEntity> picks = ctx.searchDeck(c -> logic != null && logic.equals(c.getString(Attr.EVOLUTION_LOGIC_FROM)),
                    1, 0, "Choose a card that evolves from this Pokémon.");
            if (!picks.isEmpty()) ctx.evolvePokemon(ctx.source, picks.get(0));
            ctx.shuffleDeck(null);
        };
    }

    /** Golurk V: devolve the opposing evolved Active; the highest Stage goes to the hand. */
    static AttackEffect rewindBeam() {
        return ctx -> {
            ctx.dealDamage();
            CardEntity d = ctx.defender();
            if (d != null && EffectContext.previousStage(d) != null && !ctx.effectsBlocked(d)) ctx.devolvePokemon(d, "hand");
        };
    }

    /** Gourgeist: reveal the top 6; 60 per Psychic Pokemon; those shuffle back, the rest are discarded. */
    static AttackEffect pandemonium() {
        return ctx -> {
            List<CardEntity> top = ctx.deckTop(6, ctx.playerId);
            if (!top.isEmpty()) ctx.revealCards(top);
            List<CardEntity> psychic = top.stream().filter(c -> c.isPokemon() && printedType(c, PSYCHIC)).toList();
            ctx.dealDamage(60 * psychic.size(), null, false);
            List<CardEntity> others = top.stream().filter(c -> !psychic.contains(c)).toList();
            if (!psychic.isEmpty()) ctx.shuffleIntoDeck(psychic, ctx.playerId);
            if (!others.isEmpty()) ctx.discardCards(others);
        };
    }

    /** Hypno: 30, +90 if the Defending Pokemon has a Special Condition, which it then recovers from. */
    static AttackEffect wakeUpSlap() {
        return ctx -> {
            CardEntity d = ctx.defender();
            boolean affected = d != null && !d.conditions().isEmpty();
            ctx.dealDamage(30 + (affected ? 90 : 0), null, false);
            if (affected) ctx.cureAllConditions(d);
        };
    }

    /** Jolteon VMAX: also 100 to 1 of the opponent's damaged Benched Pokemon. */
    static AttackEffect maxThunderRumble() {
        return ctx -> {
            ctx.dealDamage();
            List<CardEntity> bench = ctx.bench("opponent").stream().filter(p -> damaged(ctx, p)).toList();
            if (bench.isEmpty()) return;
            CardEntity target = ctx.choosePokemon(bench, "Choose a damaged Benched Pokémon");
            if (target != null) ctx.dealDamage(100, target, false);
        };
    }

    /** Kyurem: discard any amount of Water Energy from your Pokemon; 60 for each. */
    static AttackEffect extremeFreeze() {
        return ctx -> {
            List<CardEntity> candidates = new ArrayList<>();
            for (CardEntity p : ctx.pokemonInPlay("mine")) {
                for (CardEntity e : ctx.attachedEnergies(p)) if (Counters.energyProvidesType(e, WATER)) candidates.add(e);
            }
            if (candidates.isEmpty()) return;
            List<CardEntity> picks = ctx.chooseCards(candidates, candidates.size(), 0, "Choose any amount of Water Energy to discard");
            if (picks.isEmpty()) return;
            ctx.discardCards(picks);
            ctx.dealDamage(60 * picks.size(), null, false);
        };
    }

    /** Luvdisc: shuffle your hand into your deck, then draw one per card in the opponent's hand. */
    static AttackEffect synchrodraw() {
        return ctx -> {
            int n = ctx.handSize("opponent");
            ctx.shuffleIntoDeck(new ArrayList<>(ctx.hand(ctx.playerId)), ctx.playerId);
            ctx.draw(n);
        };
    }

    /** Lycanroc VMAX: Knock Out 1 of the opponent's Pokemon with 60 HP or less remaining. */
    static AttackEffect huntingClaw() {
        return ctx -> {
            List<CardEntity> candidates = ctx.pokemonInPlay("opponent").stream().filter(p -> p.hp() <= 60).toList();
            if (candidates.isEmpty()) return;
            CardEntity target = ctx.choosePokemon(candidates, "Choose 1 of your opponent's Pokémon with 60 HP or less remaining");
            if (target != null) ctx.knockOut(target);
        };
    }

    /** Marshadow: if the Defending Pokemon is Knocked Out during your next turn, take 1 more Prize card. */
    static AttackEffect shadowFlicker() {
        return ctx -> {
            ctx.dealDamage();
            CardEntity d = ctx.defender();
            if (d != null) ctx.addPassiveThroughOwnNextTurn(d, new Passives.ExtraPrize(1));
        };
    }

    /** Medicham V: 2 damage counters on 1 of the opponent's Pokemon; a Knock Out grants another turn. */
    static AttackEffect yogaLoop() {
        return ctx -> {
            CardEntity target = ctx.choosePokemon(ctx.pokemonInPlay("opponent"), "Choose 1 of your opponent's Pokémon");
            if (target == null) return;
            ctx.dealDamage(20, target, true);
            if (ctx.knockouts.contains(target)) ctx.takeExtraTurn();
        };
    }

    /** Raichu: 50 to each Pokemon V and Pokemon-GX in play (both sides; no W/R on the Bench). */
    static AttackEffect bigSparking() {
        return ctx -> {
            List<CardEntity> targets = new ArrayList<>(ctx.pokemonInPlay("mine"));
            targets.addAll(ctx.pokemonInPlay("opponent"));
            for (CardEntity p : targets) if (isPokemonV(p) || isGx(p)) ctx.dealDamage(50, p, false);
        };
    }

    static boolean basicFireOrLightning(CardEntity e) {
        return isBasicEnergy(e) && (printedType(e, FIRE) || printedType(e, LIGHTNING));
    }

    /** Rayquaza VMAX: discard any amount of basic Fire/Lightning Energy; +80 each. */
    static AttackEffect maxBurst() {
        return ctx -> {
            List<CardEntity> attached = ctx.attachedEnergies(ctx.source).stream().filter(Swsh7Attacks::basicFireOrLightning).toList();
            List<CardEntity> picks = List.of();
            if (!attached.isEmpty()) {
                picks = ctx.chooseCards(attached, attached.size(), 0,
                        "Discard any amount of basic Fire or Lightning Energy from this Pokémon.");
                if (!picks.isEmpty()) ctx.discardCards(picks);
            }
            ctx.dealDamage(20 + 80 * picks.size(), null, false);
        };
    }

    /** Rayquaza V: discard up to 2 basic Fire OR up to 2 basic Lightning Energy; +80 each. */
    static AttackEffect spiralBurst() {
        return ctx -> {
            List<CardEntity> attached = ctx.attachedEnergies(ctx.source);
            List<CardEntity> fire = attached.stream().filter(c -> isBasicEnergy(c) && Counters.energyProvidesType(c, FIRE)).toList();
            List<CardEntity> lightning = attached.stream().filter(c -> isBasicEnergy(c) && Counters.energyProvidesType(c, LIGHTNING)).toList();
            List<CardEntity> discarded = List.of();
            if (!fire.isEmpty() && !lightning.isEmpty()) {
                int choice = ctx.choose("Choose up to 2 Energy to discard from this Pokémon:",
                        List.of("Basic Fire Energy", "Basic Lightning Energy"));
                List<CardEntity> pool = choice == 0 ? fire : lightning;
                discarded = ctx.chooseCards(pool, Math.min(2, pool.size()), 0, "Choose up to 2 Energy to discard");
            } else if (!fire.isEmpty() || !lightning.isEmpty()) {
                List<CardEntity> pool = !fire.isEmpty() ? fire : lightning;
                discarded = ctx.chooseCards(pool, Math.min(2, pool.size()), 0, "Choose up to 2 Energy to discard");
            }
            if (!discarded.isEmpty()) ctx.discardCards(discarded);
            ctx.dealDamage(20 + 80 * discarded.size(), null, false);
        };
    }

    /** Regidrago: 240 minus 20 for each damage counter on this Pokemon. */
    static AttackEffect dragonEnergy() {
        return ctx -> ctx.dealDamage(Math.max(0, 240 - 20 * counters(ctx, ctx.source)), null, false);
    }

    /** Regieleki: discard all Lightning Energy; also 40 to 2 of the opponent's Benched Pokemon. */
    static AttackEffect teraspark() {
        return ctx -> {
            ctx.dealDamage();
            ctx.discardEnergyFrom(ctx.source, 99, e -> Counters.energyProvidesType(e, LIGHTNING), null,
                    "Discard all Lightning Energy from Regieleki");
            List<CardEntity> pool = ctx.bench("opponent");
            if (pool.isEmpty()) return;
            for (CardEntity t : ctx.chooseCards(pool, 2, null, "Choose a Benched Pokémon to take 40 damage")) {
                ctx.dealDamage(40, t, false);
            }
        };
    }

    /** Ribombee: you may move an Energy from the opponent's Active to 1 of their Benched Pokemon. */
    static AttackEffect trickySteps() {
        return ctx -> {
            ctx.dealDamage();
            CardEntity active = ctx.defender();
            List<CardEntity> bench = ctx.bench("opponent");
            if (active == null || bench.isEmpty() || ctx.effectsBlocked(active)) return;
            List<CardEntity> energies = ctx.attachedEnergies(active);
            if (energies.isEmpty()) return;
            if (!ctx.askYesNo("Move an Energy from your opponent's Active Pokémon to 1 of their Benched Pokémon?")) return;
            List<CardEntity> picked = ctx.chooseCards(energies, 1, 1, "Choose an Energy to move");
            if (picked.isEmpty()) return;
            CardEntity target = ctx.choosePokemon(bench, "Choose the Benched Pokémon to move the Energy to");
            if (target != null) ctx.moveEnergy(picked.get(0), target);
        };
    }

    /** Seedot: a random card from the opponent's hand is revealed and shuffled into their deck. */
    static AttackEffect astonish() {
        return ctx -> {
            ctx.dealDamage();
            String opp = ctx.opponentId();
            List<CardEntity> hand = ctx.hand(opp);
            if (hand.isEmpty()) return;
            CardEntity card = hand.get(ctx.ops.rng().nextInt(hand.size()));
            ctx.revealCards(List.of(card));
            ctx.shuffleIntoDeck(List.of(card), opp);
        };
    }

    /** Seismitoad: the Defending Pokemon's attacks and Retreat cost [C] more next turn. */
    static AttackEffect shakyWave() {
        return ctx -> {
            ctx.dealDamage();
            CardEntity d = ctx.defender();
            if (d == null || ctx.effectsBlocked(d)) return;
            ctx.addPassiveThroughOpponentsTurn(d, new Passives.AttackCostRaise(1));
            ctx.addPassiveThroughOpponentsTurn(d, new Passives.RetreatCostRaise(1));
        };
    }

    /** Shiftry: a damaged opposing Active and everything attached go to their hand. */
    static AttackEffect shiftadieu() {
        return ctx -> {
            CardEntity target = ctx.defender();
            if (target == null || target.hp() >= ctx.ops.maxHp(target) || ctx.effectsBlocked(target)) return;
            List<CardEntity> stack = new ArrayList<>(List.of(target));
            stack.addAll(Board.stackDescendants(target));
            ctx.putInHand(stack, false);
        };
    }

    /** Smeargle: reveal basic Energy from your hand; 30 per distinct type. */
    static AttackEffect livePainting() {
        return ctx -> {
            List<CardEntity> energies = ctx.hand(ctx.playerId).stream().filter(Swsh7Attacks::isBasicEnergy).toList();
            if (energies.isEmpty()) return;
            List<CardEntity> picks = ctx.chooseCards(energies, energies.size(), 0, "Reveal any number of basic Energy cards from your hand");
            if (picks.isEmpty()) return;
            ctx.revealCards(picks);
            Set<Integer> types = new HashSet<>();
            for (CardEntity c : picks) types.addAll(c.intList(Attr.POKEMON_TYPES));
            int amount = 30 * types.size();
            if (amount > 0) ctx.dealDamage(amount, null, false);
        };
    }

    /** Sylveon VMAX: attach an Energy from hand to a Benched Pokemon and heal 120 from it. */
    static AttackEffect preciousTouch() {
        return ctx -> {
            List<CardEntity> bench = ctx.bench("mine");
            List<CardEntity> handEnergy = ctx.hand(ctx.playerId).stream().filter(CardEntity::isEnergy).toList();
            if (bench.isEmpty() || handEnergy.isEmpty()) return;
            List<CardEntity> picks = ctx.chooseCards(handEnergy, 1, null, "Choose an Energy card to attach.");
            if (picks.isEmpty()) return;
            CardEntity target = ctx.choosePokemon(bench, "Choose 1 of your Benched Pokémon.");
            if (target != null && ctx.attachEnergy(picks.get(0), target)) ctx.heal(120, target);
        };
    }

    /** Vaporeon VMAX: a Water Pokemon from your discard onto the Bench, then up to 3 Water Energy onto it. */
    static AttackEffect bubblePod() {
        return ctx -> {
            List<CardEntity> candidates = ctx.discardPile(ctx.playerId).stream().filter(c -> c.isPokemon() && printedType(c, WATER)).toList();
            if (candidates.isEmpty()) return;
            List<CardEntity> picks = ctx.chooseCards(candidates, 1, 0, "Choose a Water Pokémon from your discard pile to put onto your Bench.");
            if (picks.isEmpty()) return;
            CardEntity pokemon = picks.get(0);
            if (!ctx.benchPokemon(pokemon)) return;
            List<CardEntity> energies = ctx.discardPile(ctx.playerId).stream()
                    .filter(c -> c.isEnergy() && Counters.energyProvidesType(c, WATER)).toList();
            if (energies.isEmpty()) return;
            for (CardEntity e : ctx.chooseCards(energies, 3, 0, "Choose up to 3 Water Energy cards from your discard pile to attach.")) {
                ctx.attachEnergy(e, pokemon);
            }
        };
    }

    /** Volcarona V: +20 per basic Energy in your discard; then shuffle those into your deck. */
    static AttackEffect surgingFlames() {
        return ctx -> {
            List<CardEntity> energy = ctx.discardPile(ctx.playerId).stream().filter(Swsh7Attacks::isBasicEnergy).toList();
            ctx.dealDamage(20 + 20 * energy.size(), null, false);
            if (!energy.isEmpty()) ctx.shuffleIntoDeck(energy, ctx.playerId);
        };
    }

    /** Wobbuffet: damage counters on the Defending Pokemon equal to those on 1 of your Benched Pokemon. */
    static AttackEffect mirrorPain() {
        return ctx -> {
            List<CardEntity> bench = ctx.bench("mine");
            if (bench.isEmpty()) return;
            CardEntity target = ctx.choosePokemon(bench, "Choose 1 of your Benched Pokémon");
            if (target == null) return;
            int n = counters(ctx, target);
            if (n > 0 && ctx.defender() != null) ctx.dealDamage(n * 10, ctx.defender(), true);
        };
    }

    /** Zygarde: 40 to 1 of the opponent's Pokemon for each Prize card the opponent has taken. */
    static AttackEffect judgmentSurge() {
        return ctx -> {
            int amount = 40 * ctx.prizesTaken("opponent");
            if (amount <= 0) return;
            CardEntity target = ctx.choosePokemon(ctx.pokemonInPlay("opponent"), "Choose 1 of your opponent's Pokémon");
            if (target != null) ctx.dealDamage(amount, target, false);
        };
    }

    // ---- Scroll Tools: attacks granted to the holder -----------------------------------------------------------

    /** Rapid Strike Scroll of the Flying Dragon. */
    public static final String FLYING_DRAGON_SCROLL = "f7a2e7e8-f18b-5d20-8e43-2f8a18506552";
    /** Single Strike Scroll of the Fanged Dragon. */
    public static final String FANGED_DRAGON_SCROLL = "b4f6ffbd-a9b6-5ffb-9a69-61944acb4dc9";

    /** Registers the Scrolls' granted attacks (Python {@code granted_abilities} on a PokemonToolCardDef). */
    static void registerGranted(EffectRegistry r) {
        r.grantedAttack(FLYING_DRAGON_SCROLL, new EffectRegistry.GrantedAttack(
                "{\"abilityType\": \"Attack\", \"title\": {\"id\": \"Meteor\"}, \"gameText\": {\"id\": \"Discard 2 Energy from this "
                        + "Pok\\u00e9mon. This attack does 90 damage to 1 of your opponent's Pok\\u00e9mon. (Don't apply Weakness and "
                        + "Resistance for Benched Pok\\u00e9mon.)\"}, \"abilityID\": \"2b392ec8-2bc5-552f-91db-c6ec13d0d749\", "
                        + "\"cost\": {\"Fire\": 1, \"Lightning\": 1}, \"damage\": 0, \"amountOperator\": \"\"}",
                holder -> holder.hasSubtype("Rapid Strike"),
                EffectRegistry.AttackSpec.of(meteor())));
        r.grantedAttack(FANGED_DRAGON_SCROLL, new EffectRegistry.GrantedAttack(
                "{\"abilityType\": \"Attack\", \"title\": {\"id\": \"Superstrong Slash\"}, \"gameText\": {\"id\": \"Discard all "
                        + "Energy from this Pok\\u00e9mon.\"}, \"abilityID\": \"c1f5fe9a-9805-508d-b665-a78d9e9e4966\", \"cost\": "
                        + "{\"Fighting\": 1, \"Metal\": 2, \"Colorless\": 2}, \"damage\": 300, \"amountOperator\": \"\"}",
                holder -> holder.hasSubtype("Single Strike"),
                EffectRegistry.AttackSpec.of(AttackEffects.selfEnergyDiscard(0, true, null))));
    }

    /** Rapid Strike Scroll's Meteor: discard 2 Energy, then 90 to 1 of the opponent's Pokemon. */
    static AttackEffect meteor() {
        return ctx -> {
            ctx.discardEnergyFrom(ctx.source, 2, null, null, "Discard 2 Energy from this Pokémon");
            List<CardEntity> targets = ctx.pokemonInPlay("opponent");
            if (targets.isEmpty()) return;
            CardEntity target = ctx.choosePokemon(targets, "Choose 1 of your opponent's Pokémon");
            if (target != null) ctx.dealDamage(90, target, false);
        };
    }
}
