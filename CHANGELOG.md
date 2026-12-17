# Changelog

## Unreleased

## 0.3.0 - 2026-12-17

### Changed

- `signStep` now requests sponsored transfers on Base, Ethereum, Polygon,
  their testnets, Tempo and Tempo Moderato. Turnkey pays the network fee.
  Keep using the same inputs and submit the returned signature as usual.
  Solana signing is unchanged.
- Upgrade all signers that use the same wallet on a network together.
  Once Tesser records the first sponsored request, it permanently rejects
  legacy signatures for that wallet on that network, even if Turnkey later
  declines the request.

## 0.2.1 - 2026-11-19

### Deprecated

- `TesserErrorDetail.uiMessage()`. `ui_message` is meant for Tesser's
  dashboard, and the Tesser API will stop returning it to API-key requests on
  a date to be announced. It is still parsed when present; after that date
  `uiMessage()` will return `null`. Use `errorMessage()` instead, and
  `errorCode()` for logic.

## 0.2.0 - 2026-11-08

### Added

- `apiBaseUrl` is optional again, and `new LocalSigner(signing)` is back,
  along with `new LocalSigner(signing, httpClient)`. Code written for 0.0.3
  needs no change. Ethereum wallet creation now makes a network request: it
  needs outbound HTTPS (see the upgrade note), its future completes after the
  request rather than immediately (don't rely on `getNow`), and it can fail
  with `APIError`, `ConnectionError` or `TimeoutError`. Custom runtime images
  must include the `java.net.http` module.
- Without `apiBaseUrl`, the first Ethereum `signCreateWallet` tries
  production and, if production does not accept your signing key, sandbox,
  and the signer remembers that environment for later calls. If neither
  accepts your signing key, the `APIError` from production is thrown.

### Changed

- With `apiBaseUrl` set, behaviour is unchanged: only that URL is used.
- The examples build the signer without `apiBaseUrl`.

### Upgrade note

- 0.0.x made no network requests. Ethereum wallet creation now needs outbound
  HTTPS to `api.tesser.xyz`, and to `api-sandbox.tesser.xyz` for sandbox
  signing keys.

## 0.1.0 - 2026-11-08

### Added

- `LocalSigner.signStep(...)` supports `TEMPO_MODERATO`.
- `LocalSigner` accepts an optional `java.net.http.HttpClient`, for example
  to configure a proxy.

### Changed

- **Breaking:** `LocalSigner` requires an `apiBaseUrl`
  (`new LocalSigner(signing, apiBaseUrl)`): `https://api.tesser.xyz` in
  production, `https://api-sandbox.tesser.xyz` in sandbox. It must be an
  https URL. A trailing `/` or `/v1` is removed.
- `LocalSigner.signCreateWallet(...)` for `STABLECOIN_ETHEREUM` fetches the
  request to sign from the Tesser API and checks that it matches your
  parameters before signing. The method signature and result format are
  unchanged.
- `signCreateWallet` can fail with `TesserError.APIError`,
  `TesserError.ConnectionError`, and `TesserError.TimeoutError` when fetching
  the request. `ConnectionError`, `TimeoutError`, and an `APIError` with
  status 429 or 5xx are safe to retry; an `APIError` with any other 4xx
  status fails the same way on retry. A fetched request that does not match
  fails with `TesserError.SigningError`, and nothing is signed.

### Removed

- **Breaking:** the `LocalSigner(SigningConfig)` constructor.

### Fixed

- `TEMPO` steps were signed with the wrong transaction type and were rejected.
  `LocalSigner.signStep(...)` now signs `TEMPO` and `TEMPO_MODERATO` steps as
  Tempo transactions: the SDK authorizes the transaction with your API key,
  without changing it; Tesser completes the transfer, broadcasts it, and pays
  the network fee.

## 0.0.3 - 2026-09-23

### Added

- `TEMPO` in the supported step-signing network list.

### Fixed

- The README install snippets referenced `0.0.1`, which was never published;
  they now match `gradle.properties`. The `create-wallet` link now lands on the
  walkthrough in `examples/README.md` instead of a bare directory listing.
- All three examples share one `HttpClient` with a connect timeout and apply a
  per-request timeout, replacing a fresh client per call with no timeout at
  all, where a stalled connection would hang the run past its own deadlines.

### Security

- `ci.yml` now declares `permissions: contents: read` instead of inheriting the
  repository default token permissions, and `release.yml` scopes
  `contents: write` to the publish job that actually pushes the tag; the gate
  job runs read-only.

## 0.0.1 - 2026-09-12

### Added

- Initial release. `LocalSigner.signCreateWallet` and `LocalSigner.signStep`,
  at parity with the Kotlin SDK's 0.0.4 wire output, verified byte-for-byte by
  `GoldenBodyParityTest` against fixtures generated from the Kotlin SDK.
- Sealed `TesserError` hierarchy with `ConfigError`, `APIError`,
  `ConnectionError`, `TimeoutError` and `SigningError`.
- Three wallet types: `STABLECOIN_ETHEREUM`, `STABLECOIN_SOLANA`,
  `STABLECOIN_STELLAR`. Ethereum is exercised end-to-end against Tesser staging;
  Solana and Stellar are not yet verified against the live API.
- `module-info.java` exporting only `xyz.tesser.sdk.java` and
  `xyz.tesser.sdk.java.error`. `xyz.tesser.sdk.java.internal.*` is now
  unreachable from a modular consumer, not merely undocumented. Replaces the
  `Automatic-Module-Name` manifest attribute, which the JVM ignores once a real
  descriptor is present. The `apiCheck` lockfile now covers the descriptor, so a
  change to `exports` or `requires` shows up as an API diff.
- `SECURITY.md` with a private vulnerability-reporting channel, and a Dependabot
  configuration for Gradle and GitHub Actions.

### Changed

These diverge from the Kotlin SDK deliberately. None of them change the signed
body, so `GoldenBodyParityTest` is unaffected.

- **ECDSA nonces are now RFC 6979 deterministic** rather than random. A verifier
  cannot tell how `k` was derived, so this is invisible on the wire, but it
  removes the failure mode where a weak or misseeded `SecureRandom` leaks the
  private scalar. Stamping the same body with the same key now reproduces the
  same signature.
- **`LocalSigner`'s constructor verifies the key pair.** It derives the public
  point from `privateKey` and compares it to `publicKey`, throwing
  `ConfigError` on a mismatch instead of producing a well-formed stamp that
  authenticates nowhere. Points are compared rather than hex, so uppercase and
  uncompressed encodings of the correct key still pass. A malformed private key
  is now also rejected at construction rather than on the first `sign*` call;
  the "signing methods never throw synchronously" contract is unchanged.
- **`SigningConfig.toString()` masks `privateKey`.** The record-generated
  version printed the raw private scalar, so any incidental stringification (a
  framework properties dump, an exception carrying the config) leaked the key.
  `equals`/`hashCode` are unchanged.
- `signStep(step, null)` now fails the returned future instead of being silently
  accepted.

### Removed

- `internal.util.Redact`. It had no callers, its Javadoc claimed a use that did
  not exist, and its pattern did not match `privateKey`, the one key it would
  most plausibly have been pointed at.

### Fixed

- **`sign-rebalance-step-webhooks` example no longer signs webhook payloads.**
  It required the `step.signature_requested` event to carry this run's
  `rebalance_id`, and it now re-reads the step over an authenticated `GET`
  before signing, so the transaction bytes never originate from an
  unauthenticated POST. Request bodies are capped at 64 KiB and the event queue
  is bounded.
- `sign-rebalance-step-polling` example no longer treats an empty `steps` array
  as fatal; a freshly-created rebalance can briefly return one, which is exactly
  what the polling loop exists to absorb.
- All three examples parse the OAuth `access_token` with Jackson rather than a
  regex, and `create-wallet` builds its request body with `ObjectMapper` rather
  than string concatenation.

### Security

- The Gradle distribution is pinned by SHA-256 in `gradle-wrapper.properties`.
- `release.yml` passes `workflow_dispatch` inputs to the shell through `env:`
  rather than `${{ }}` interpolation.
