# Security Review Plan — YuhaSkins

This document is the threat model and the security checklist that Stage 9 verifies
against the implementation.

## 1. Assets and trust boundaries

| Asset | Boundary |
|---|---|
| Server main thread stability | Untrusted network input, GUI input |
| Database contents (shared across servers) | External API responses, user input |
| External API credentials (MineSkin key, DB passwords) | Config files, logs, error messages |
| Other players' library entries | GUI clicks, commands, public/private visibility |
| Server network (SSRF) | User-supplied URLs forwarded to MineSkin |
| Client display (skin textures) | External texture payloads applied to profiles |

## 2. Threats and mitigations

### 2.1 User-supplied URL (`/skin url`, GUI option 1)

| Threat | Mitigation |
|---|---|
| Non-HTTPS URL, credentials in URL (`https://user:pass@host`) | Rejected by `SkinUrlValidator` (scheme must be `https`, no userinfo) |
| SSRF: pointing at internal hosts (`127.0.0.1`, `10.0.0.0/8`, `169.254.169.254`, `localhost`, `.local`, IPv6 loopback/ULA/link-local, decimal/octal IP tricks) | Host must be a public DNS name that resolves only to public IPs (checked via `InetAddress` with all returned addresses public, reject private/loopback/link-local/multicast/unspecified); IP literals rejected entirely; DNS-rebinding window acknowledged (MineSkin fetches the URL, not the Minecraft server, so the primary exposure is MineSkin's egress, not ours — we still refuse obviously internal targets and never fetch the URL ourselves) |
| Allowed URL format mismatch with MineSkin (`mineskin.org`, `mineskin.eu`, direct image links) | Allowlist configurable (`security.allowed-url-hosts`, default: validated https image URLs per MineSkin docs; documented exactly in docs/skin-sources.md) |
| Oversized / non-image payload | Never downloaded server-side; MineSkin validates; error mapped to `invalid-image` |
| Redirect-based bypass | No redirects followed by us (we don't fetch), URL must be final form |
| Credentials leak via error logs | URLs are logged at FINE only with userinfo stripped; API keys never logged (redaction filter) |

### 2.2 Username input

- Must match `^[A-Za-z0-9_]{1,16}$` (current Mojang username rules); no unicode
  homoglyphs, no whitespace.
- Resolved by usernames only through the official Mojang endpoint; the returned
  UUID is validated as a well-formed UUID and the textures property is validated
  (base64 decodes, JSON parses, has `textures.SKIN.url` on allowed
  `http(s)://textures.minecraft.net/texture/...` host) before storing/applying.
- URL encoding of path segments; never string-concatenated into the request line.

### 2.3 Texture property handling

- `textures` value must base64-decode to a JSON object whose `textures.SKIN.url`
  points at `textures.minecraft.net` (or the configured allowlist for Bedrock
  conversion results); `signature` (when present) must be base64; value length
  caps (value ≤ 4 KiB, signature ≤ 2 KiB) enforced before DB write and before
  putting into a profile.
- Invalid external responses are rejected and never persisted.

### 2.4 Configuration & secrets

- MineSkin API key and DB passwords may be set via `${ENV_VAR}` placeholders.
- Log redaction: the logging layer replaces values of keys matching
  `password|secret|token|api[-_]?key` with `***`; config dumps on reload never print
  raw values.
- Config files are written by the plugin only if missing; no world-writable perms.
- No hardcoded credentials anywhere in source; a unit test scans resources for
  suspicious literal keys (basic guard).

### 2.5 Permissions & ownership

- Every command node checks its permission (table in command-design.md).
- Library operations always scope SQL by `player_uuid = ?` (or `visibility='PUBLIC'`
  for public browsing) in addition to code-level ownership checks.
- Admin nodes default to `op`.
- GUI handlers re-validate actor + menu instance + slot mapping on every click;
  inventory clicks always cancelled; no item can be extracted from any YuhaSkins
  inventory (prevents item duplication via anvil/chest interactions).
- Anvil fallback: result slot clicks are consumed; placeholder item is restored on
  close; concurrent open of two anvils by the same player is prevented.

### 2.6 SQL

- 100% prepared statements with bound parameters; dynamic identifiers (table
  prefix, schema) only from validated config constants matching `[A-Za-z0-9_]+`.
- Migrations are fixed constants in code; no user input reaches DDL.

### 2.7 Concurrency / DoS

- Per-player single-flight: one pending external request per player.
- Global semaphore for external HTTP calls (MineSkin/Mojang) with bounded queue;
  excess requests fail fast with `rate-limited`/`busy` message.
- Global cooldown honoring 429 `Retry-After` / MineSkin rate-limit fields.
- Bounded caches (Caffeine or equivalent, maximum size + TTL + expireAfterAccess).
- Bounded DB executor queue; rejected tasks produce a clean error, never block.
- HTTP timeouts (connect 5 s, request 15 s default, configurable).
- Disconnect handling: futures for offline players are dropped safely.

### 2.8 Supply chain

- Dependency versions pinned; Gradle dependency verification (checksums) enabled in
  CI; `dependency-review.yml` on PRs; GitHub Actions pinned to commit SHAs for
  third-party actions (official `actions/*` may use major tags but are reviewed).
- No runtime downloads of executable code by YuhaSkins itself, except Paper's
  built-in Maven library loader for pinned coordinates (Paper verifies checksums
  via its repository metadata/HTTPS).
- Release artifacts built only by CI from tagged commits; SHA-256 published.

### 2.9 Logging & privacy

- No full URLs with query strings in logs above FINE; IP addresses never logged.
- Debug logging configurable, off by default, rate-limited per category.
- Exceptions from external APIs logged once per failure class per minute (no log flood).

## 3. Review procedure (Stage 9)

1. Static review checklist against each item above with file/line references.
2. Unit tests for validators: `SkinUrlValidatorTest`, `UsernameValidatorTest`,
   `TexturePropertyValidatorTest`, `ConfigRedactionTest`, `SqlInjectionShapeTest`
   (asserts no `Statement` usage).
3. Manual pentest-style checks: anvil duplication attempts, GUI click spoofing
   (clicking slots of a closed/stale menu), `/skin` with crafted arguments, URL
   edge cases (`http://`, `file://`, IP literals, credentials, unicode hosts).
4. `./gradlew dependencyCheckAnalyze`-style audit is not assumed; use
   `dependency-review.yml` + `gradle dependencies` manual review at release.
5. Findings logged in `docs/security.md` (final state) and fixed before release.
