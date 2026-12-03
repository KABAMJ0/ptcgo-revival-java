# Handoff: making the Java repo standalone

Goal (from the user): the Java server runs with no Python and no Python repo checkout.
Chosen approach: card data is committed here; templates and images are fetched by a Java downloader on first run.

## Done
- Native Java asset bundles (`unity/`, `bundles/`); all tests pass (commit 78d70a2).
- `catalog/` exported once from Python with `tools/export_catalog.py` (in the Python repo):
  20,949 cards in 182 sets, 462 products, 48,909 strings, formats, shop defaults, static payloads.
  Re-run after card/product/set changes:
  `PYTHONPATH=. ./venv/bin/python tools/export_catalog.py ../ptcgo-revival-java/catalog`
- `catalog/AvatarScan.java`: Java port of Python's avatar-item discovery (scans `*avatar*` bundles).
  It compiles but is NOT wired in and NOT tested yet.

## Next steps
1. Wire `AvatarScan.scan(List.of(cfg.bundleDir, cfg.externalCacheDir))` into `Main`; when it returns non-null,
   use it for the `avatar_archetypes` payload (add a `put` override to `StaticPayloads`). The exported payload
   has only the 19 fallback items because this container had no avatar bundles.
2. Start the server against `catalog/` (`PTCGO_CATALOG_DIR` defaults to `catalog`) and check it loads; run `mvn -q -B test`.
   Compare a few exported cards with the Python wire output (the ArchetypeEncoder oracle test).
3. Java first-run downloader (task #5): fetch a zip of `ptcgo/templates` (61 MB) and the tracked `ptcgo/assets` (73 MB)
   from `PTCGO_ASSET_PACK_URL`, check its sha256, unpack it into `assets/` and `templates/`. Change the `Config` defaults so they stop
   pointing at `../ptcgo-revival`. The user has to host the zip (CDN or a GitHub release).
4. Card art downloader in Java (port `tools/fetch_art_cdn.py`: pokemontcg.io, then scrydex, then tcgdex, and malie.io for Energy).
5. Update CLAUDE.md, `.claude/migration-checklist.md`, then commit and push to `claude/gallant-franklin-ct20zx`.

## Still Python-only
The card effects for every set except SWSH7 and the earlier batches, V-UNION and LEGEND, tutorial and league, the admin panel, MariaDB support, the wiring for tournament
matches, foil-mask generation, and the card tools (import set, conformance, fuzzer).

## Update: user wants zero dependence on the Python repo (no PTCGO_ASSET_DIR pointing at it)
Running the jar alone gives "Generated 0 bundle descriptors. Preloading: []" and the client shows a preload error after stage 1.
A fresh Python install's bundles come only from its tracked files plus the downloaded card art, with no original-game files:
- tracked `ptcgo/assets` (Logos, two landing pages, products/coins/packs PNGs; zip 74 MB) + `ptcgo/server/asset_map.json`
- tracked `ptcgo/templates` (card_bundle + 10 cosmetic templates; zip 52 MB; largest file 13 MB)
Plan: put both into the Java repo (as `assets/` and `templates/`, which are already the Config defaults relative to the working directory),
plus zips in `releases/` (each under GitHub's 100 MB limit) that the jar unpacks on first start when `assets/` is missing.
Then port `tools/fetch_art_cdn.py` to Java for the card art (~14 GB, public CDNs). Releases can't be created from a cloud session (HTTP 403).

## Live test on the user's laptop (latest jar, localhost)
Works: the preload stage, login (after `--gen-cert` for the dialled host), and loading the catalogue.
Broken (reported by the user, not investigated yet; the user asked not to fix these yet):
- Versus matches don't work.
- Opening packs doesn't work.
- "A lot" more doesn't work yet. Get the server log around each failure and look for `No handler registered`, `CLIENT ERROR` and exceptions.
Known unanswered message: `GetRandomAvatarDeck` (the avatar editor's gender switch).
