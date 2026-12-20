# Security

This document reflects the implemented controls and the review checklist from
`plans/security-review.md`.

## Input validation

- Usernames: `^[A-Za-z0-9_]{1,16}$`.
- URLs: `https` only, no credentials, port 443, no IP literals, no reserved/local
  suffixes, every resolved address must be public, max 256 characters
  (`SkinUrlValidator`, unit tested). MineSkin performs the actual fetch; YuhaSkins
  never downloads user-supplied URLs itself.
- **DNS safety**: syntax checks are pure and non-blocking; DNS resolution runs on a
  dedicated bounded executor with a 5 s hard timeout and never on a server thread
  (`SkinUrlValidator.validateDnsAsync`). Rejected address classes: loopback,
  unspecified, multicast, link-local, IPv4 private ranges, IPv6 unique-local
  (fc00::/7), documentation (2001:db8::/32) and IPv4-mapped/compatible IPv6 forms
  whose embedded IPv4 is not public. DNS failures are typed (`DNS_FAILURE`) and
  never leak resolver or network details to players.
- **Redirects**: YuhaSkins' own HTTP client never follows redirects
  (`HttpClient.Redirect.NEVER`, regression-tested). Because the plugin never fetches
  user URLs, no post-redirect revalidation surface exists in our code; what MineSkin
  does with the URL is governed by their service (their redirect following is limited
  to an allowlist of hosts).
- Texture properties (from Mojang, MineSkin, Bedrock API, or stored rows): base64 +
  JSON parse, `textures.SKIN.url` host must be `textures.minecraft.net` (or a
  configured extra host), value ≤ 4 KiB, signature ≤ 2 KiB (`TexturePropertyParser`).
- All external responses are treated as untrusted; malformed data is rejected and
  typed errors are surfaced.

## SQL

- Prepared statements with bound parameters everywhere; no string concatenation of
  values.
- The only dynamic identifier is the table prefix, sanitized to `[a-z0-9_]` and
  length-limited.
- Migration statements are code constants.

## Permissions and ownership

- Every command node checks its permission; admin nodes default to `op`.
- Library operations are scoped by `player_uuid` at SQL level and ownership is
  re-checked in code; the GUI validates clicks against the holder instance and
  actor, never against client-supplied item data.
- Every click/drag inside YuhaSkins inventories (including the anvil fallback) is
  cancelled — no item can be inserted, extracted or duplicated.
- `yuhaskins:sync` messages are accepted only when the payload UUID equals the
  sender's UUID (or, from a server connection, targets an online player with a newer
  revision); they can at most trigger a fresh database read of the player's own
  selection.

## Secrets and logging

- Passwords and API keys support `${ENV_VAR}` substitution; `LogRedactor` masks
  sensitive keys and URL credentials before logging.
- No secrets in source or bundled resources.
- Debug logging is opt-in and rate-limited by failure class.

## Resource exhaustion

- Per-player single-flight for external requests.
- Global pacing limiter for Mojang/MineSkin and backoff on 429.
- Bounded caches and bounded storage queue.
- Request timeouts on every HTTP call.

## Supply chain

- Dependencies pinned in `gradle/libs.versions.toml`.
- GitHub Actions: `dependency-review.yml` (fails on high severity and AGPL);
  release artifacts built only by CI and published with `SHA256SUMS`.
- PacketEvents is bundled (GPL-3.0, compatible with this project's GPL-3.0 license);
  Adventure and Gson are not bundled (server-provided to avoid duplicate classes).
- GitHub Actions: all third-party actions are pinned to immutable commit SHAs;
  workflows request the minimum permissions (`contents: read` for CI,
  `contents: write` only for the release/prepare workflows).
- Release artifacts are built by CI from the verified commit only; the release
  script refuses a tag that points anywhere else and verifies artifact checksums
  before publication (`docs/release-process.md`).

## Review status

Checklist items above are implemented and covered by unit tests
(`ValidatorsTest`, `TexturePropertyParserTest`, `AsyncTtlCacheTest`, repository
contract tests for ownership/page bounds). A dedicated penetration-test pass (GUI
click spoofing, anvil duplication attempts with a real client, crafted plugin
messages) is part of the manual acceptance checklist and has not been performed in
the headless sandbox.
