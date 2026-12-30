# AS Completions Vision Contract (service-to-service)

Audience: the insight backend client that calls AgentSphere (AS) completions for image /
scanned-page OCR and description. Pure-text callers are unaffected by this extension.

Status: implemented on branch `kb/05-completions-vision` (ticket 05). Auth is UNCHANGED:
the existing waived `/api/v1/api/*` prefix plus `code`/`subject` identity is kept; no HMAC
signature is added (explicit decision, tracked as security debt for future hardening).

## 1. Endpoint

```
POST {as-base-url}/api/v1/api/completions
Content-Type: application/json
```

No Authorization header is required (waived open-API prefix). Identity is carried in the
request body via `code` + `subject` and resolved against the AS identity provider binding.

## 2. Identity (dedicated service account)

- `code`: identity provider code registered in AS (max 64 chars).
- `subject`: subject of a DEDICATED service account in that provider (max 512 chars).
  The account must be an active member of a tenant bound to an enterprise root.
  Do NOT reuse an end-user subject: VLM audit is system-level (service account).
- `businessType`: selects the enterprise-shared, ACTIVE completions configuration
  (max 64 chars). It must match the configuration provisioned for the caller's
  enterprise root (e.g. `knowledgeVlm`). The configuration binds the prompt template,
  the model route (and fallbacks), and optional output schema / sampling config.

The prompt template configured in AS should reference `{{task}}` (and may reference other
input fields or `{{input}}`). `{{input}}` is serialized WITHOUT the `images` key, so base64
payloads never leak into prompt text.

## 3. Request

```json
{
  "code": "insight",
  "subject": "svc-insight-kb",
  "businessType": "knowledgeVlm",
  "input": {
    "task": "Extract all text from the scanned page and describe any charts. Reply in the document's language.",
    "images": [
      "data:image/png;base64,iVBORw0KGgoAAAANSUhEUg==",
      "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQ==",
      "data:image/webp;base64,UklGRg=="
    ]
  }
}
```

Conventions:

- `input.images`: array of base64 data URLs (`data:image/<subtype>;base64,<payload>`).
  Inline only; remote URLs are rejected. Order is preserved in the model message.
- `input.task`: natural-language instruction; referenced by the prompt template as `{{task}}`.
- Other input fields are allowed and resolved by `{{field}}` placeholders as usual.
- `images` absent, `null`, or `[]` => pure-text call (byte-identical legacy behavior).

### Size limits (server-enforced, A0100 on violation)

| Limit | Value |
|---|---|
| Max images per call | 5 |
| Max length of one data URL string | 10 MiB chars (10 * 1024 * 1024, ~7.5 MiB binary) |
| Data URL format | must start with `data:image/` and contain `;base64,` |
| Server call timeout per route | `hri-ai.completions.call-timeout`, default 60 s |

Clients should downscale/compress pages before encoding; a scanned page at ~200 DPI JPEG
is typically well under 1 MiB.

## 4. Routing behavior

- Image calls are dispatched ONLY to routes with `supportsAttachment=true`, in the
  configured route/fallback order (relative order preserved).
- If no bound route is attachment-capable, the call FAILS CLOSED with `C0011`
  (no silent text degradation). Insight should treat this as FAILED-retryable and
  surface an operator action (bind a vision-capable enterprise-shared route).
- Route failures (timeout, 5xx, empty key) fall through to the next capable route;
  if all fail, the call returns `C0008`.
- Pure-text calls keep the legacy routing: all bound routes in order, no filtering.

## 5. Response (HTTP 200)

```json
{
  "content": "{\"text\":\"...\",\"description\":\"...\"}",
  "model": "vision-model-name",
  "usage": { "prompt_tokens": 1234, "completion_tokens": 256, "total_tokens": 1490 }
}
```

- `content`: raw model output string. If the completions configuration defines an
  output schema, the model is instructed to return JSON matching it; the client must
  still parse defensively.
- `model`: the model name of the route that actually answered.
- `usage`: provider usage map (may be empty `{}` when the provider reports none).

## 6. Errors

Error envelope (all non-200 responses):

```json
{
  "errorCode": "C0011",
  "errorNamespace": "completions",
  "errorMessage": "No attachment-capable model route for image input",
  "userTip": "Bind a route with supportsAttachment=true",
  "timestamp": "2026-12-30T12:00:00"
}
```

HTTP mapping: `A0300` -> 403; other business errors -> 400; unexpected errors -> 500.
Note: identity failure (`A0200`) is HTTP 400 with `errorCode=A0200` (not HTTP 401).

| errorCode | HTTP | Meaning | Client guidance |
|---|---|---|---|
| A0100 | 400 | Invalid request: images not an array / not data URLs / too many / too large; blank code/subject; tenant not available | Fix payload; do not blind-retry |
| A0200 | 400 | code+subject cannot be resolved to an active identity | Check service account provisioning |
| A0300 | 403 | Caller is not an active member of the bound tenant | Check tenant membership |
| C0001 | 400 | No ACTIVE enterprise completions configuration for businessType | Check businessType / provisioning |
| C0005 | 400 | Configuration has no active prompt version | Operator action in AS admin |
| C0006 | 400 | No model route bound / route missing | Operator action in AS admin |
| C0008 | 400 | All routes failed (timeout / provider error) | Retryable with backoff |
| C0009 | 400 | Bound route is not enterprise-shared | Operator action in AS admin |
| C0011 | 400 | Image input but no attachment-capable route | FAILED-retryable; operator must bind a vision route |

## 7. Privacy / persistence

- Image bytes are forwarded inline to the model provider and are NOT persisted by AS.
  The call record stores the input JSON with `images` replaced by `"[omitted N image(s)]"`.
- Tenant isolation for knowledge data stays in insight storage/retrieval; AS only
  resolves the caller's enterprise root for configuration/route scoping.

## 8. Compatibility

- Pure-text requests (no `images` key) behave byte-identically to the previous version:
  same prompt rendering, same route order, same call record content.
- Existing callers need no change. The vision extension is additive: new input key,
  new error code `C0011`, new validation only when `images` is present and non-empty.
