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
