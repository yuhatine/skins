# Skin Sources

## Premium username (Mojang official APIs)

Flow: username → UUID → signed profile textures.

| Step | Endpoint | Notes |
|---|---|---|
| Name → UUID | `GET https://api.mojang.com/users/profiles/minecraft/<name>` | 404 = unknown player, 400 = malformed |
| UUID → textures | `GET https://sessionserver.mojang.com/session/minecraft/profile/<uuid>?unsigned=false` | signature required; unsigned responses are rejected |
| UUID → current name | `GET https://api.minecraftservices.com/minecraft/profile/lookup/<uuid>` | optional metadata |

- Usernames must match `^[A-Za-z0-9_]{1,16}$`.
- Username changes are handled correctly: resolution always targets the **current**
  profile of the name (the removed name-history endpoint is not used).
- Returned texture properties are validated: base64 JSON, `textures.SKIN.url` on
  `textures.minecraft.net`, bounded sizes.
- Caching: name→UUID 6 h (TTL configurable), negative results 2 min, profiles 6 h.
  `/skin update` clears the caches first.
- Pacing: per-host limiter (1 request / 1.5 s) plus typed handling of Mojang's 429
  (empty body, no `Retry-After`) as `rate-limited` with a 3 s retry hint.
- No third-party fallback APIs are used (trust boundary kept to official hosts).

## Image URL (MineSkin V2)

Flow: URL validation → `POST /v2/queue` → `GET /v2/queue/<jobId>` polling (2 s
interval, up to 30 polls) → `skin.texture.data.value/signature`. If the queue
endpoint answers 404/405 the client falls back to synchronous `POST /v2/generate`
with a 120 s timeout.

### URL validation (client-side, before MineSkin is contacted)

- scheme must be `https` (no `http`, no `file`, no data URLs);
- no credentials in the URL; port 443 only;
- host must be a DNS name; IP literals (IPv4/IPv6/numeric) are rejected;
- reserved/local suffixes (`localhost`, `.local`, `.internal`, `.lan`, `.home.arpa`,
  `.test`, `.example`, `.invalid`, …) are rejected;
- every resolved address must be public (loopback, private, link-local, multicast and
  unspecified are rejected);
- length ≤ 256 characters (MineSkin's limit).

MineSkin performs the actual download; these checks are defence in depth and are unit
tested (`ValidatorsTest`).

### What MineSkin accepts (documented by MineSkin)

- Images must be **PNG, 64×64 or 64×32, roughly 1–20 KB**, reachable via a URL that
  answers HEAD with `Content-Type: image/png` and `Content-Length` in range.
- MineSkin blocks private hosts itself (`blocked_url_host`) and follows redirects only
  for a small allowlist (imgur, NameMC, novaskin, minesk.in, …). Direct image URLs are
  the reliable input.
- Requests use `Authorization: Bearer <api-key>` when `mineskin.api-key` is set and
  always send `User-Agent: YuhaSkins/<version> (Paper)`.
- Rate limiting: the client maintains a global pacing window updated from
  `rateLimit.next.relative` / `delay.millis`; 429 surfaces as `rate-limited` with a
  retry hint. Anonymous keys are limited much more strictly than free/paid keys.
- Error codes map to localized messages: `invalid_image` / `invalid_image_url` /
  `invalid_content_type` → invalid image; `blocked_url_host` / `validation_error` →
  URL not allowed; `no_account_available` / `skin_change_failed` /
  `generator_timeout` / `job_failed` → service unavailable; `invalid_api_key` family →
  service unavailable (detail in logs at debug).
- Generated textures are cached per URL (24 h default) and persisted content-addressed
  in `ys_skin_textures`.

## No other sources in 1.0.0

- No Mojang skin uploads (requires real Microsoft/Minecraft accounts).
- No `axolotl:` or other third-party proxy schemes.
- Bedrock skins: see [bedrock-integration.md](bedrock-integration.md).
