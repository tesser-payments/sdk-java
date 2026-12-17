package xyz.tesser.sdk.java.internal.signing;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;
import xyz.tesser.sdk.java.SignStepOptions;
import xyz.tesser.sdk.java.SignedStepResult;
import xyz.tesser.sdk.java.SignedStepResultMetadata;
import xyz.tesser.sdk.java.SigningConfig;
import xyz.tesser.sdk.java.StepForSigning;
import xyz.tesser.sdk.java.internal.util.Json;

public final class SignStepActivity {

    private SignStepActivity() {}

    /**
     * @param opts reserved for future per-call tuning; no field is read yet, but it is still
     *     null-checked so a null cannot sit undetected in caller code until the first option lands
     * @param clock injected for deterministic bodies in tests
     */
    public static CompletableFuture<SignedStepResult> sign(
            SigningConfig signing,
            StepForSigning step,
            SignStepOptions opts,
            Stamp stamp,
            LongSupplier clock) {
        try {
            // Inside the try, so it fails the future rather than throwing at the
            // call site: the contract LocalSigner documents and FutureSemanticsTest pins.
            Objects.requireNonNull(opts, "SignStepOptions must not be null");
            String bodyJson = buildStepBody(signing, step, clock);
            return stamp.stamp(signing, bodyJson)
                    .thenApply(stamped -> buildResult(step, bodyJson, stamped));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private static String buildStepBody(
            SigningConfig signing, StepForSigning step, LongSupplier clock) {
        if (NetworkType.SOLANA.equals(step.network())) {
            ObjectNode body = Json.newObject();
            body.put("type", "ACTIVITY_TYPE_SIGN_TRANSACTION_V2");
            body.put("timestampMs", Long.toString(clock.getAsLong()));
            body.put("organizationId", signing.enclaveId());
            ObjectNode parameters = body.putObject("parameters");
            parameters.put("signWith", step.signWith());
            parameters.put("unsignedTransaction", step.unsignedTransaction());
            parameters.put("type", "TRANSACTION_TYPE_SOLANA");
            return Json.write(body);
        }

        NetworkType network = NetworkType.resolveSponsoredNetwork(step.network());
        SponsoredTransaction transaction =
                SponsoredTransaction.decode(step.unsignedTransaction(), network);
        ObjectNode body = Json.newObject();
        body.put("type", "ACTIVITY_TYPE_ETH_SEND_TRANSACTION_V2");
        body.put("timestampMs", Long.toString(clock.getAsLong()));
        body.put("organizationId", signing.enclaveId());
        ObjectNode parameters = body.putObject("parameters");
        parameters.put("from", step.signWith());
        parameters.put("caip2", "eip155:" + transaction.chainId());
        parameters.put("sponsor", true);
        ObjectNode call = parameters.putArray("calls").addObject();
        call.put("to", transaction.to());
        call.put("data", transaction.data());
        if (transaction.value().signum() != 0) {
            call.put("value", transaction.value().toString());
        }
        return Json.write(body);
    }

    private static SignedStepResult buildResult(
            StepForSigning step, String bodyJson, StampResult stamped) {
        ObjectNode composite = Json.newObject();
        composite.put("body", bodyJson);
        composite.put("stamp", stamped.stampHeaderValue());
        String signature =
                Base64.getEncoder()
                        .encodeToString(Json.write(composite).getBytes(StandardCharsets.UTF_8));
        return new SignedStepResult(
                signature,
                step.unsignedTransaction(),
                new SignedStepResultMetadata(
                        stamped.stampHeaderName(), stamped.stampHeaderValue(), bodyJson));
    }
}
