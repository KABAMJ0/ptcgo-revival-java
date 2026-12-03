package com.ptcgo.revival.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ScenarioEncoderTest {
    @Test
    void matchesPythonFreshAccountScenarioResponse() throws Exception {
        byte[] response = ScenarioEncoder.allScenarios(Set.of());
        assertEquals("e88e06f14961facf4422a1a20d4a7408f07d01ee7b72f7ee5d762dff54376871",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(response)));
    }
}
