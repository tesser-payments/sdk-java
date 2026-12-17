# `sign-rebalance-step-polling` example

End-to-end harness that exercises the Tesser rebalance flow using **polling**
instead of webhooks:

1. Authenticate via OAuth `client_credentials`.
2. Create a rebalance via `POST /v1/treasury/rebalances`.
3. Poll `GET /v1/treasury/rebalances/{id}` until the first step is in
   `signature_requested` status with a populated `unsigned_transaction`.
4. Sign the step locally with `LocalSigner.signStep`.
5. POST the signature to `/v1/treasury/rebalances/{id}/steps/{stepId}/sign`.
6. Poll for `completed` for up to five minutes by default.

> **Status:** this example is **compile-verified only**. It builds and fails
> with the expected message when environment variables are absent, but the full
> round trip has not been exercised; that needs Tesser staging credentials.
>
> Use this variant while Tesser webhook delivery is unreliable; it does not
> require a tunnel, public URL, or webhook subscription. The webhook variant
> lives in [`../sign-rebalance-step-webhooks`](../sign-rebalance-step-webhooks)
> and remains the preferred long-term shape once webhooks are dependable.

---

## Prerequisites

Same baseline as [`examples/create-wallet`](../README.md): Java 17, the Gradle
wrapper (`./gradlew`), and Tesser staging credentials. **No tunnel or webhook
subscription required.**

## Setup

```bash
cp examples/sign-rebalance-step-polling/.env.example examples/sign-rebalance-step-polling/.env.local
$EDITOR examples/sign-rebalance-step-polling/.env.local
```

Fill in:

- API and signing-key vars (same shape as `examples/create-wallet/.env.example`).
- `FROM_ACCOUNT_ID` / `FROM_AMOUNT` / `FROM_CURRENCY` / `FROM_NETWORK` (the last three optional) for the source.
- `TO_ACCOUNT_ID` / `TO_CURRENCY` / `TO_NETWORK` (the last two optional) for the destination.

## Run

```bash
set -a && source examples/sign-rebalance-step-polling/.env.local && set +a
./gradlew :examples:sign-rebalance-step-polling:run
```

## Expected output

```text
Signer ready for enclave=org_...
Fetching access token from https://dev-awqy75wdabpsnsvu.us.auth0.com/oauth/token (audience=https://sandbox.tesserx.co) ...
Creating rebalance: POST https://sandbox.tesserx.co/v1/treasury/rebalances
Request payload: {"desired":{"from":{...},"to":{...}}}
Rebalance created: id=reb_...
Polling rebalance reb_... until step is `signature_requested` ...
  step status=created (unsigned_transaction=null)
  step status=signature_requested (unsigned_transaction=present)
Signing step step_... for transfer reb_... (signWith=0x..., network=BASE_SEPOLIA) ...
Local signature produced (... chars)
Submitting signature: POST https://sandbox.tesserx.co/v1/treasury/rebalances/reb_.../steps/step_.../sign
Step submitted. API response: {...}
Polling rebalance until the step's status is `completed` ...
  step status=submitted completed_at=null failed_at=null
  step status=confirmed completed_at=null failed_at=null
  step status=completed completed_at=2026-... failed_at=null
Rebalance complete. step.id=step_... status=completed completed_at=2026-...
```

`Step submitted.` means Tesser accepted the signature. A sponsored send
can still be waiting for broadcast. If the example times out before
`completed`, check the original step with `GET /v1/treasury/rebalances/{id}`.
Do not sign again or create another rebalance while the outcome is unknown.

## Notes on the port

This is the webhook example's flow with the listener replaced by a polling loop.
Relative to the Kotlin original:

| Kotlin | Java |
|---|---|
| `delay(2.seconds)` | `Thread.sleep(...)`; this is a plain blocking program with no coroutine scope |
| `withTimeout(2.minutes) { … }` | a deadline computed once with `System.nanoTime()`, checked before each sleep |
| `kotlinx.serialization` `JsonObject` | Jackson `JsonNode` |
| `runBlocking { signer.signStep(step) }` | `signer.signStep(step).join()` |
| `jsonPrimitive.contentOrNull` | `node.path(field).asText(null)`; returns null for both a missing field and an explicit JSON `null`, which is what the `failed_at` check depends on |

Note that `join()` wraps failures in `CompletionException`; unwrap with
`getCause()` to reach the underlying `TesserError`.

## Troubleshooting

| Symptom | Diagnosis | Fix |
|---|---|---|
| `status=confirmed` at the end of the wait | The transaction was mined and is waiting for finality. | Check the same rebalance later. For future transfers, set `COMPLETION_WAIT_MINUTES` to change the default five-minute wait. |
| `Missing required environment variable: ...` | `set -a && source ...` did not run, or the variable is uncommented | Re-source `.env.local`. Confirm the variable has a value. |
| `OAuth token exchange failed: 401` | Bad `API_CLIENT_ID` / `API_CLIENT_SECRET` | Re-copy from the Tesser dashboard. |
| `POST .../v1/treasury/rebalances failed: 422` | Bad rebalance request (missing fields, currency mismatch, unsupported network, etc.) | Inspect the API error message. Confirm `from`/`to` fields match Tesser's account/currency expectations. |
| `Timed out after PT2M waiting for step to reach \`signature_requested\`` | Tesser hasn't transitioned the step yet (provider issue, balance issue, network outage) | Inspect the rebalance via the Tesser dashboard. Common causes: source account has no balance, network is paused, or step prep is stuck. |
| `Step ... failed_at=...` thrown during polling | Tesser marked the step failed before signing or before finalization | The error includes `status_reasons` from the API; surface that to Tesser support. |
| `Account ... has no crypto_wallet_address` | Source `FROM_ACCOUNT_ID` is not a wallet-backed account | Use a different account. The example only signs transactions for crypto wallets. |
| `POST .../sign failed: 422 ... bad signature` | Tesser rejected the signature. | Check that the signing key is registered for the wallet and that the wallet address and network match the step. For sponsored transfers, inspect the chain and call locally. Keep the signature private. |
| `POST .../sign failed: 409` | A request is in progress or the step or wallet state conflicts with the signature. | For `idempotency-0001`, wait briefly and retry the identical request with the same `Idempotency-Key`. For other conflicts, check the error code and the original step. Do not make a new submission while the outcome is unknown. |
| `Settlement unknown` | The wait expired before the step reached `completed`. | Check the original rebalance for a later update. |
| `Could not resolve org.bouncycastle:...` | Network blocked Maven Central | Check VPN/proxy. Maven Central must be reachable for the SDK dependency. |
