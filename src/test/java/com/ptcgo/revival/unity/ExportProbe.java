package com.ptcgo.revival.unity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Writes Java-built bundles to $PROBE_OUT for an external UnityPy cross-check. */
@EnabledIfEnvironmentVariable(named = "PROBE_OUT", matches = ".+")
class ExportProbe {
    @Test
    void export() throws Exception {
        Path out = Path.of(System.getenv("PROBE_OUT"));
        Path py = RealBundlesTest.pythonRepo();
        byte[] template = Files.readAllBytes(py.resolve("ptcgo/templates/card_bundle/00000000000000000000000001000000/__data"));
        List<BundleBuilder.Image> imgs = new ArrayList<>();
        int n = 0;
        for (String f : List.of("GrassEnergy_1", "LightningEnergy_4", "FightingEnergy_6")) {
            imgs.add(new BundleBuilder.Image(String.format("%03d", ++n), Images.decode(Files.readAllBytes(py.resolve("ptcgo/assets/cards/Free_Energy/" + f + ".png")))));
        }
        byte[] set = BundleBuilder.cardSet(template, "en_US_TST", imgs, false);
        Files.write(out.resolve("card_set.bundle"), set);
        BundleOps.Loaded l = BundleOps.load(set);
        BundleOps.trimTextures(l, "TST", "grass", Map.of(1, Set.of("grass"), 2, Set.of("lightning"), 3, Set.of("fighting")));
        BundleOps.renameCab(l, BundleBuilder.cabName("TST_grass"));
        Files.write(out.resolve("card_grass.bundle"), l.save(UnityBundle.Packer.LZ4));
        Files.write(out.resolve("card_android.bundle"), BundleOps.retargetAndroid(set, UnityBundle.Packer.LZ4));
        byte[] sleeves = Files.readAllBytes(py.resolve("ptcgo/templates/cosmetic_templates/cardSleeves.template"));
        Files.write(out.resolve("sleeves.bundle"), BundleBuilder.cosmetic(sleeves, "cardSleeves",
                List.of(new BundleBuilder.Image("MySleeve", imgs.get(0).pixels())), List.of("http://127.0.0.1:8000")));
        byte[] lp = Files.readAllBytes(py.resolve("ptcgo/assets/bundleCache/en_US_LandingPage_CRR87_3/00000000000000000000000001000000/__data"));
        Files.write(out.resolve("landing.bundle"), BundleBuilder.landing(lp, "en_US_LandingPage_Custom",
                List.of(new BundleBuilder.Image("holly_landingpage", Images.decode(Files.readAllBytes(py.resolve("ptcgo/assets/landing_pages/holly.png")))))));
        byte[] logos = Files.readAllBytes(py.resolve("ptcgo/assets/bundleCache/en_US_Logos/00000000000000000000000001000000/__data"));
        Files.write(out.resolve("logos_android.bundle"), BundleOps.retargetAndroid(logos, UnityBundle.Packer.LZ4));
    }
}
