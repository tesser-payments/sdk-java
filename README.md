# Tesser Java SDK

Java SDK for the [Tesser API](https://docs.tesser.xyz). Produces locally-signed
payloads (wallet creation, rebalance step signing) ready to submit to the
Tesser API. Targets Java 17+.

## Install

**Gradle (Kotlin DSL):**

```kotlin
dependencies {
    implementation("xyz.tesser:sdk-java:0.2.1")
}
```

**Maven:**

```xml
<dependency>
    <groupId>xyz.tesser</groupId>
    <artifactId>sdk-java</artifactId>
    <version>0.2.1</version>
</dependency>
```

Published on [Maven Central](https://central.sonatype.com/artifact/xyz.tesser/sdk-java).

## Quick start

```java
import java.util.concurrent.CompletableFuture;
import xyz.tesser.sdk.java.*;

public class Example {
    public static void main(String[] args) {
        LocalSigner signer = new LocalSigner(new SigningConfig(
            System.getenv("SIGNING_PUBLIC_KEY"),
            System.getenv("SIGNING_PRIVATE_KEY"),
            System.getenv("SIGNING_ENCLAVE_ID")));

        CompletableFuture<SignedResult> future = signer.signCreateWallet(
            new CreateWalletParams("My wallet", WalletType.STABLECOIN_ETHEREUM));

        // Pass signature straight into POST /v1/accounts/wallets:
        //   { "signature": ..., "name": "My wallet",
        //     "type": "stablecoin_ethereum", "is_managed": true }
        System.out.println(future.join().signature());
    }
}
```

For runnable end-to-end scripts, see [`examples/create-wallet`](./examples#create-wallet)
(wallet creation), [`examples/sign-rebalance-step-webhooks`](./examples/sign-rebalance-step-webhooks)
(rebalance step signing driven by Tesser webhooks), and
[`examples/sign-rebalance-step-polling`](./examples/sign-rebalance-step-polling)
(same flow over polling; use this while webhook delivery is unreliable).
Env setup, the runtime sequence, and troubleshooting are covered per example:
`create-wallet` in the [examples README](./examples/README.md), the two
rebalance flows in their own READMEs.

## Set the API URL (optional)

You don't need to set anything. `new LocalSigner(signing)` works with
production and sandbox signing keys.

Setting `apiBaseUrl` only helps on sandbox. Without it, the first Ethereum
`signCreateWallet` of each signer calls production first, which rejects a
sandbox key, and then calls sandbox. With `apiBaseUrl` set to sandbox, the
signer skips that extra call, so wallet creation is faster. In production,
leave it unset: production is already tried first.

```java
LocalSigner signer = new LocalSigner(
    signing,
    "https://api-sandbox.tesser.xyz"
);
```

- Only Ethereum `signCreateWallet` calls the Tesser API. `signStep` makes no
  network calls, so this setting does not affect it.
- When set, only this URL is used, with no fallback. It must match the
  environment of your signing key.
- Also set it if your network allows only one Tesser host.

## What's included

- `new LocalSigner(signing)` works with production and sandbox signing keys.
  See [Set the API URL (optional)](#set-the-api-url-optional).
  Send your own API requests to the environment of your signing key.
  An optional `java.net.http.HttpClient` can be passed to configure a proxy.
- `LocalSigner.signCreateWallet(...)` signs a wallet-creation request. For
  `STABLECOIN_ETHEREUM`, it first fetches the request to sign from the Tesser
  API and checks that it matches your parameters. The private key never leaves
  the JVM.
- `LocalSigner.signStep(...)` authorizes a [sponsored transfer](#sponsored-transfers)
  or a Solana transaction using the step from `step.signature_requested`.
  For a rebalance, submit the returned `signature` to
  `POST /v1/treasury/rebalances/{transferId}/steps/{stepId}/sign`.
- Three wallet types: `STABLECOIN_ETHEREUM`, `STABLECOIN_SOLANA`, and
  `STABLECOIN_STELLAR`. Tesser currently supports managed wallets for
  `STABLECOIN_ETHEREUM` only.
- Sealed `TesserError` hierarchy. The signer reports `ConfigError` for bad
  input (a mismatched key pair, an invalid `apiBaseUrl`, if set, an unknown
  wallet type) and `SigningError` for any signing failure or a fetched request that
  does not match your parameters. Fetching the request can fail with
  `APIError`, `ConnectionError`, or `TimeoutError`. `ConnectionError`,
  `TimeoutError`, and an `APIError` with status 429 or 5xx are safe to retry;
  an `APIError` with any other 4xx status fails the same way on retry.
  Without `apiBaseUrl`, if neither environment accepts your signing key, the
  `APIError` from production is thrown.
- A JPMS module descriptor. The published jar is the named module
  `xyz.tesser.sdk.java` and exports only `xyz.tesser.sdk.java` and
  `xyz.tesser.sdk.java.error`; `xyz.tesser.sdk.java.internal.*` is `public` only
  because Java has no `internal` keyword, and the descriptor makes it genuinely
  unreachable from a modular consumer.

## Key handling

Two things are worth knowing before you construct a `SigningConfig`:

- **The key pair is checked at construction.** `LocalSigner` derives the public
  point from `privateKey` and compares it to `publicKey`, failing with
  `ConfigError` if they are not a pair. Without that check a mismatch produces a
  perfectly well-formed stamp that authenticates nowhere, and you find out from
  an opaque rejection several hops away. Points are compared, not hex, so an
  uppercase or uncompressed encoding of the correct key is fine.
- **The private key stays in the heap.** `SigningConfig.privateKey` is a
  `String`: immutable, possibly interned, and visible in a heap dump for as long
  as the config is reachable. `toString()` masks it, so an incidental log line
  or properties dump will not leak it, but the SDK cannot erase the value
  itself. Treat any component holding a `SigningConfig` as holding key material.

ECDSA nonces are RFC 6979 deterministic, so signing the same body with the same
key twice produces the same signature. This is invisible on the wire: a
verifier checks `(r, s)` against the public key and cannot tell how `k` was
derived. Deterministic nonces remove the failure mode where a weak or
misseeded `SecureRandom` would leak the private scalar.

## Future semantics

Every signing method returns a `CompletableFuture`. Three properties are worth
knowing, and all three are pinned by tests so they cannot regress:

- **Signing runs on the calling thread.** Nothing is dispatched to the common
  `ForkJoinPool`. `signStep` and `signCreateWallet` for Solana and Stellar
  return a future that is already complete. `signCreateWallet` for
  `STABLECOIN_ETHEREUM` first waits for a request to Tesser, so its future
  completes later, on a thread of the `HttpClient`.
- **Failures arrive as a failed future, not a synchronous throw.** This holds
  for *exceptions*. `Error` and its subclasses (a `NoClassDefFoundError` from a
  missing Bouncy Castle, an `OutOfMemoryError`) still propagate from the call
  site, because catching them to stuff into a future would do more harm than
  good. The one deliberate exception is `LocalSigner`'s constructor, which
  validates eagerly: `IllegalArgumentException` for a blank field,
  `TesserError.ConfigError` for a malformed or mismatched key pair or an
  invalid `apiBaseUrl`, if set. Construction
  is not a future-returning operation, and a configuration error is worth
  finding once at startup rather than on every call.
- **`LocalSigner` is thread-safe and reentrant.** The only state is the
  environment remembered after the first Ethereum wallet request; a single
  `LocalSigner` may be shared across concurrent calls.

### Unwrapping errors

If signing fails, `get()` throws `ExecutionException` and `join()` throws
`CompletionException`. Use `getCause()` to inspect the SDK error.

A callback such as `whenComplete` or `exceptionally` can receive the error
directly or wrapped in `CompletionException`. For example, when `signStep`
rejects an invalid sponsored transaction, a callback attached directly
to the returned future receives `TesserError.SigningError`.

```java
try {
    signer.signStep(step).join();
} catch (CompletionException e) {
    if (e.getCause() instanceof TesserError.ConfigError ce) { /* handle */ }
}
```

## Sponsored transfers

This feature is available in the local build. The published version
`0.2.1` in the installation examples still uses legacy signing.

Pass the step's `unsigned_transaction`, wallet address and network to
`LocalSigner.signStep` as usual. The network determines which format to use.

| Transaction | Networks |
| --- | --- |
| EIP-1559 (`0x02`) | `BASE`, `BASE_SEPOLIA`, `ETHEREUM`, `ETHEREUM_SEPOLIA`, `POLYGON`, `POLYGON_AMOY` |
| Tempo (`0x76`) | `TEMPO`, `TEMPO_MODERATO` |

The SDK checks the chain and signs a request to execute one call with the
original destination, data and value. Your application submits the returned
`signature` to Tesser. Tesser checks the call and forwards the request to
Turnkey, which chooses the nonce and gas settings, broadcasts the transaction
and pays the network fee.

**Upgrade all signers that share a wallet on a network together.** Once
Tesser records the first sponsored request for that wallet on that network,
it permanently rejects new legacy signatures there. This takes effect
before Turnkey responds.

On `SOLANA`, the SDK still signs the original transaction. A sponsored transaction
must have a destination and a valid access list. Tempo transactions must
contain exactly one call and no validity window because the sponsored
request cannot preserve a time limit.

The returned future fails with `TesserError.ConfigError` for an unknown
network or `TesserError.SigningError` for a chain mismatch or invalid
transaction.

## Reporting a vulnerability

See [SECURITY.md](./SECURITY.md). Please do not open a public issue for a
security report.

## Contributing

Building, testing, lint, binary compatibility checks, and the release runbook,
including the GitHub Actions secrets required to publish, live in
[CONTRIBUTING.md](./CONTRIBUTING.md).

## License

[Apache 2.0](./LICENSE).
