package xyz.tesser.sdk.java;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import xyz.tesser.sdk.java.internal.util.Json;

public final class SponsoredSigningFixtures {
    private SponsoredSigningFixtures() {}

    public static JsonNode load() throws IOException {
        return load("sponsored-signing.json");
    }

    public static List<JsonNode> cases(String group) throws IOException {
        List<JsonNode> cases = new ArrayList<>();
        load().get(group).forEach(cases::add);
        load("sponsored-signing-jvm.json").get(group).forEach(cases::add);
        return cases;
    }

    private static JsonNode load(String name) throws IOException {
        try (InputStream in =
                SponsoredSigningFixtures.class.getResourceAsStream("/fixtures/" + name)) {
            return Json.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    public static StepForSigning step(JsonNode fixture) {
        return new StepForSigning(
                "step_abc",
                "reb_123",
                fixture.get("unsignedTransaction").asText(),
                "0x34826A8579512E428f57A0B1d5a803A09324c53c",
                fixture.get("network").asText());
    }

    public static final StepForSigning SOLANA =
            new StepForSigning(
                    "step_abc",
                    "reb_123",
                    "0xdeadbeef",
                    "11111111111111111111111111111111",
                    "SOLANA");
}
