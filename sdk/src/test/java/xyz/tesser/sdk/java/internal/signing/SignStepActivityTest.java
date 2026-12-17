package xyz.tesser.sdk.java.internal.signing;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import xyz.tesser.sdk.java.LocalSigner;
import xyz.tesser.sdk.java.SignedStepResult;
import xyz.tesser.sdk.java.SigningConfig;
import xyz.tesser.sdk.java.SponsoredSigningFixtures;
import xyz.tesser.sdk.java.StepForSigning;
import xyz.tesser.sdk.java.TestKeys;
import xyz.tesser.sdk.java.error.TesserError;
import xyz.tesser.sdk.java.internal.util.Json;

class SignStepActivityTest {
    private static final SigningConfig CFG = TestKeys.config("org_test_step");
    private final LocalSigner signer = new LocalSigner(CFG, StubHttpClient.unused());

    @TestFactory
    List<DynamicTest> signsOneSponsoredCallOnEachSupportedChain() throws IOException {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode fixture : SponsoredSigningFixtures.cases("valid")) {
            StepForSigning step = SponsoredSigningFixtures.step(fixture);
            String description = fixture.path("description").asText(step.network());
            tests.add(
                    DynamicTest.dynamicTest(
                            description, () -> assertSponsoredCall(CFG, step, fixture)));
        }
        return tests;
    }

    @Test
    void sameTransactionUsesEachSignersKeyOrganizationAndWallet() throws Exception {
        JsonNode fixture = SponsoredSigningFixtures.load().get("valid").get(0);
        StepForSigning original = SponsoredSigningFixtures.step(fixture);
        SigningConfig otherSigning =
                new SigningConfig(
                        "037cf27b188d034f7e8a52380304b51ac3c08969e277f21b35a60b48fc47669978",
                        "0".repeat(63) + "2",
                        "org_other");
        StepForSigning otherStep =
                new StepForSigning(
                        original.id(),
                        original.transferId(),
                        original.unsignedTransaction(),
                        "0x1111111111111111111111111111111111111111",
                        original.network());
        assertSponsoredCall(CFG, original, fixture);
        assertSponsoredCall(otherSigning, otherStep, fixture);
    }

    private static void assertSponsoredCall(
            SigningConfig config, StepForSigning step, JsonNode fixture) throws Exception {
        LocalSigner signer = new LocalSigner(config, StubHttpClient.unused());
        SignedStepResult result = signer.signStep(step).get();
        ObjectNode parameters = Json.newObject();
        parameters.put("from", step.signWith());
        parameters.set("caip2", fixture.get("caip2"));
        parameters.put("sponsor", true);
        parameters.putArray("calls").add(fixture.get("call"));
        assertThat(result.unsignedTransaction()).isEqualTo(step.unsignedTransaction());
        assertSignedBody(result, "ACTIVITY_TYPE_ETH_SEND_TRANSACTION_V2", parameters, config);
    }

    @TestFactory
    List<DynamicTest> decodingErrorsFailTheFutureWithoutThrowingSynchronously() throws IOException {
        List<DynamicTest> tests = new ArrayList<>();
        for (JsonNode fixture : SponsoredSigningFixtures.cases("invalid")) {
            tests.add(
                    DynamicTest.dynamicTest(
                            fixture.get("description").asText(),
                            () -> {
                                StepForSigning step = SponsoredSigningFixtures.step(fixture);
                                CompletableFuture<SignedStepResult> future = signer.signStep(step);
                                assertThat(future).isCompletedExceptionally();
                                assertThat(future)
                                        .failsWithin(Duration.ZERO)
                                        .withThrowableOfType(ExecutionException.class)
                                        .withCauseInstanceOf(TesserError.SigningError.class);
                            }));
        }
        return tests;
    }

    @Test
    void keepsTheFullUnsigned256BitValueAndNormalizesHex() throws Exception {
        String transaction =
                "0x02F83E018080808094112233445566778899AABBCCDDEEFF0011223344A0"
                        + "FF".repeat(32)
                        + "8180C0";
        StepForSigning step =
                new StepForSigning(
                        "step_abc",
                        "reb_123",
                        transaction,
                        "0x34826A8579512E428f57A0B1d5a803A09324c53c",
                        "ETHEREUM");
        SignedStepResult result = signer.signStep(step).get();
        assertThat(result.unsignedTransaction()).isEqualTo(transaction);
        JsonNode call = Json.readTree(result.metadata().body()).at("/parameters/calls/0");
        assertThat(call.get("to").asText()).isEqualTo("0x112233445566778899aabbccddeeff0011223344");
        assertThat(call.get("value").textValue())
                .isEqualTo(
                        "115792089237316195423570985008687907853269984665640564039457584007913129639935");
        assertThat(call.get("data").asText()).isEqualTo("0x80");
    }

    @Test
    void signsTheOriginalSolanaTransaction() throws Exception {
        StepForSigning step = SponsoredSigningFixtures.SOLANA;
        SignedStepResult result = signer.signStep(step).get();
        ObjectNode parameters = Json.newObject();
        parameters.put("signWith", step.signWith());
        parameters.put("unsignedTransaction", step.unsignedTransaction());
        parameters.put("type", "TRANSACTION_TYPE_SOLANA");
        assertThat(result.unsignedTransaction()).isEqualTo(step.unsignedTransaction());
        assertSignedBody(result, "ACTIVITY_TYPE_SIGN_TRANSACTION_V2", parameters, CFG);
    }

    private static void assertSignedBody(
            SignedStepResult result, String type, ObjectNode parameters, SigningConfig config)
            throws Exception {
        var metadata = result.metadata();
        JsonNode envelope =
                Json.readTree(
                        new String(
                                Base64.getDecoder().decode(result.signature()),
                                StandardCharsets.UTF_8));
        ObjectNode expectedEnvelope = Json.newObject();
        expectedEnvelope.put("body", metadata.body());
        expectedEnvelope.put("stamp", metadata.stampHeaderValue());
        assertThat(envelope).isEqualTo(expectedEnvelope);
        assertThat(metadata.stampHeaderName()).isEqualTo("X-Stamp");
        ApiKeyStampTest.assertValidStamp(
                metadata.body(), metadata.stampHeaderValue(), config.publicKey());

        JsonNode body = Json.readTree(metadata.body());
        String timestamp = body.get("timestampMs").asText();
        assertThat(timestamp).matches("[1-9][0-9]{12}");
        ObjectNode expected = Json.newObject();
        expected.put("type", type);
        expected.put("timestampMs", timestamp);
        expected.put("organizationId", config.enclaveId());
        expected.set("parameters", parameters);
        assertThat(body).isEqualTo(expected);
    }
}
