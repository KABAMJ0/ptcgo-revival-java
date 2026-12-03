package com.ptcgo.revival;

import com.ptcgo.revival.auth.CasTickets;
import com.ptcgo.revival.catalog.Catalog;
import com.ptcgo.revival.db.AccountRepository;
import com.ptcgo.revival.db.PlayerRepository;
import com.ptcgo.revival.deck.DeckValidator;
import com.ptcgo.revival.deck.FormatManager;
import com.ptcgo.revival.deck.RulesDeckValidator;
import com.ptcgo.revival.deck.ThemeDecks;
import com.ptcgo.revival.db.Database;
import com.ptcgo.revival.http.HttpApp;
import com.ptcgo.revival.net.ClientRegistry;
import com.ptcgo.revival.net.GameServer;
import com.ptcgo.revival.packet.AuthHandler;
import com.ptcgo.revival.packet.CatalogHandler;
import com.ptcgo.revival.packet.DataSyncHandler;
import com.ptcgo.revival.packet.HandshakeHandler;
import com.ptcgo.revival.packet.PacketHandler;
import com.ptcgo.revival.packet.PacketRouter;
import com.ptcgo.revival.social.FriendMatchStarter;
import com.ptcgo.revival.social.GameChatRouter;
import com.ptcgo.revival.social.SocialModule;
import com.ptcgo.revival.packet.QuestHandler;
import com.ptcgo.revival.progression.Progression;
import com.ptcgo.revival.progression.Seasons;
import com.ptcgo.revival.db.QuestRepository;
import com.ptcgo.revival.db.VersusRepository;
import com.ptcgo.revival.packet.StaticDataHandler;
import com.ptcgo.revival.tls.TlsContexts;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

public final class Main {
    static com.ptcgo.revival.bundles.AutoBundle autoBundle(Config cfg, Catalog catalog) {
        java.util.LinkedHashSet<String> bases = new java.util.LinkedHashSet<>(List.of(cfg.clientBaseUrl(null),
                "http://" + cfg.publicHost + ":" + cfg.httpPort, "http://127.0.0.1:8000"));
        return new com.ptcgo.revival.bundles.AutoBundle(cfg.assetDir, cfg.bundleDir, cfg.templateDir, cfg.assetMapFile,
                new ArrayList<>(bases), catalog);
    }

    public static void main(String[] args) throws Exception {
        Config cfg = new Config();
        if (args.length > 0 && args[0].equals("--gen-cert")) {
            String host = args.length > 1 ? args[1] : cfg.publicHost;
            TlsContexts.generate(cfg, host, true);
            System.out.println("Wrote " + cfg.keystorePath + " for " + host);
            return;
        }
        if (args.length > 0 && args[0].equals("--strip-bundles")) {
            com.ptcgo.revival.bundles.BundleService.stripStaleBundles(cfg.bundleDir);
            return;
        }
        Database db = new Database(cfg);
        db.migrate();
        AccountRepository accounts = new AccountRepository(db);
        Catalog catalog = Catalog.load(cfg.catalogDir);
        com.ptcgo.revival.shop.ShopModule shop = com.ptcgo.revival.shop.ShopModule.create(cfg, db, catalog);
        if (args.length > 1 && args[0].equals("--create-admin")) { // --create-admin <name> <password>
            var admin = accounts.create(args[1], args.length > 2 ? args[2] : "password", true);
            if (admin.isPresent()) shop.starter.grant(admin.get().accountId());
            System.out.println(admin.isPresent() ? "Created admin " + args[1] : "Username already exists");
            return;
        }
        if (args.length > 0 && args[0].equals("--build-bundles")) { // --build-bundles [SET ...]: no server, just bundles
            var auto = autoBundle(cfg, catalog);
            if (args.length > 1) auto.generateCardBundles(new java.util.HashSet<>(List.of(args).subList(1, args.length)));
            else auto.run();
            return;
        }
        var avatarPayload = com.ptcgo.revival.catalog.AvatarScan.scan(
                List.of(cfg.bundleDir, cfg.externalCacheDir));
        if (avatarPayload != null) catalog.payloads().put("avatar_archetypes", avatarPayload);
        ThemeDecks themes = ThemeDecks.load(cfg.catalogDir);
        // Server-wide card bans (an admin table in the Python server) are not ported: nothing is banned.
        FormatManager formats = FormatManager.load(cfg.catalogDir, catalog, themes, guid -> false, System::currentTimeMillis);
        DeckValidator validator = new RulesDeckValidator(catalog, formats, themes);
        Services services = new Services(cfg, accounts, new PlayerRepository(db), new CasTickets(), new ClientRegistry(),
                catalog, validator,
                new Progression(new QuestRepository(db), new VersusRepository(db), Seasons.loadBundled(),
                        new com.ptcgo.revival.db.DailyLoginRepository(db, com.ptcgo.revival.progression.DailyRewards.loadBundled(),
                                catalog, java.time.Instant::now, java.util.random.RandomGenerator.getDefault())),
                shop.starter);
        // Friend matches need the match engine; until then accepting a challenge fails cleanly for both players.
        com.ptcgo.revival.game.match.VersusModule versus = com.ptcgo.revival.game.match.VersusModule.create(services, themes);
        SocialModule social = SocialModule.create(services, versus.manager(), versus.manager());
        List<PacketHandler> groups = new ArrayList<>(List.of(new HandshakeHandler(), new AuthHandler(), new DataSyncHandler(),
                new CatalogHandler(), new StaticDataHandler(), new QuestHandler(), new com.ptcgo.revival.packet.ContentHandler(),
                shop.shopHandler(), shop.redemptionHandler()));
        groups.addAll(social.handlers());
        // Real brackets and async runs need the match engine; until it plugs in, tournaments cancel and refund cleanly.
        com.ptcgo.revival.tournament.TournamentModule tournaments = com.ptcgo.revival.tournament.TournamentModule.create(services,
                versus.tournamentRunner(),
                com.ptcgo.revival.tournament.AsyncTournamentMatchmaker.UNAVAILABLE);
        groups.addAll(tournaments.handlers());
        groups.addAll(versus.handlers());
        PacketRouter router = new PacketRouter(groups);
        // Asset bundles, all in Java (Python auto_bundle + strip_stale_bundles + prepare_virtual_bundles).
        if (cfg.autoBundle) autoBundle(cfg, catalog).run();
        com.ptcgo.revival.bundles.BundleService.stripStaleBundles(cfg.bundleDir);
        com.ptcgo.revival.bundles.BundleService bundles = com.ptcgo.revival.bundles.BundleService.fromConfig(cfg, catalog);
        bundles.refresh();
        if (cfg.prepareBundles) bundles.prepareVirtualBundles();
        try (HttpApp http = new HttpApp(services, bundles);
             GameServer game = new GameServer(services, router, TlsContexts.serverContext(cfg))) {
            http.start(cfg.httpPort);
            game.start(cfg.tcpPort);
            new CountDownLatch(1).await();
        }
    }
}
