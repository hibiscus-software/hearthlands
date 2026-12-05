/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import software.hibiscus.hearthlands.terrain.TerrainSettings;

class TerrainSettingsCodecTest {
    @Test
    void presetJsonMatchesDefaults() throws Exception {
        try (Reader reader = new InputStreamReader(
            TerrainSettingsCodecTest.class.getResourceAsStream("/data/hearthlands/worldgen/world_preset/hearthlands.json"),
            StandardCharsets.UTF_8
        )) {
            JsonObject preset = JsonParser.parseReader(reader).getAsJsonObject();
            JsonObject settings = preset.getAsJsonObject("dimensions")
                .getAsJsonObject("minecraft:overworld")
                .getAsJsonObject("generator")
                .getAsJsonObject("settings");
            TerrainSettings decoded = TerrainSettingsCodec.CODEC.parse(JsonOps.INSTANCE, settings).getOrThrow();
            assertEquals(TerrainSettings.DEFAULT, decoded);
        }
    }

    @Test
    void emptySettingsUseDefaults() {
        TerrainSettings decoded = TerrainSettingsCodec.CODEC.parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        assertEquals(TerrainSettings.DEFAULT, decoded);
    }

    @Test
    void defaultsAreWrittenSoWorldsKeepTheirSettings() {
        var json = TerrainSettingsCodec.CODEC.encodeStart(JsonOps.INSTANCE, TerrainSettings.DEFAULT).getOrThrow().getAsJsonObject();
        assertTrue(json.getAsJsonObject("rivers").has("meander_amplitude"));
        assertTrue(json.has("sea_level"));
    }

    @Test
    void roundTrips() {
        var json = TerrainSettingsCodec.CODEC.encodeStart(JsonOps.INSTANCE, TerrainSettings.DEFAULT).getOrThrow();
        assertEquals(TerrainSettings.DEFAULT, TerrainSettingsCodec.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
    }
}
