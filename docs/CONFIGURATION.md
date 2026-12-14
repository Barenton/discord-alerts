# Server configuration

The server creates `config/discord-alerts.toml` with sending disabled. Set `enabled = true` after adding a webhook and a route. Run `/discordalerts validate` to catch unknown keys, invalid URLs and missing webhook references before reloading.

## Routing

For `economy.tax.updated`, the mod applies settings in this order. Each table overrides only the values it defines.

1. `[defaults]`
2. `[routes.economy]`
3. `[routes."economy.tax"]`
4. `[routes."economy.tax.updated"]`

A route matches whole segments. For example, `economy.tax` also matches `economy.tax.updated` but skips `economy.taxation`.

Define each destination under `[webhooks.name]` with a required `url` and optional `username` and `avatar_url`. Use HTTPS for Discord. Treat the full URL as a secret.

| Route or default key | Meaning |
| --- | --- |
| `webhook` | Destination name. Setting this in `[defaults]` sends unmatched events there too. |
| `username`, `avatar_url` | Override the webhook identity. |
| `title`, `footer` | Used when the sending mod omits the corresponding text. |
| `color` | RGB integer from 0 to 16777215. An explicit alert color takes priority. Otherwise the route color overrides the severity color. |
| `mention` | Message text above the embed, such as a role mention. |
| `allowed_mentions` | Defaults to false. Enabling it permits user, role and everyone mentions. Enable only on trusted routes. |

## Delivery settings

Put these keys before the first TOML table.

| Key | Default | Meaning |
| --- | ---: | --- |
| `enabled` | false | Accept new alerts for configured destinations. |
| `server_name` | empty | Prefix the embed footer with the server name. |
| `queue_capacity` | 1000 | Maximum outstanding alerts, including retries and the active request. |
| `connect_timeout_ms` | 5000 | Connection timeout. |
| `request_timeout_ms` | 10000 | Timeout per HTTP attempt. |
| `shutdown_flush_timeout_ms` | 3000 | Time to drain the queue. Zero cancels immediately. |

One worker sends requests in order per webhook. The old `worker_threads` key is accepted but ignored. During retry delays the worker can serve another webhook. A slow request still occupies the worker until it finishes or times out.

Network errors, HTTP 5xx and HTTP 429 allow up to three attempts. A retry can duplicate a message if the first request arrived but its response was lost. A rate limit over five seconds fails the current alert. While more than five seconds remain, later alerts to the same endpoint fail without a request. URLs differing only by query string share a cooldown.

## Reloads and shutdown

Queued alerts keep their original destinations, even if a reload disables sending. Check that the queue is empty before retiring a webhook.

A full queue drops the newest alert. At shutdown the worker discards any backlog left after the drain timeout and interrupts the active request. Cleanup can take another 250 ms. An interrupted request may already have reached Discord.

Status counters reset on restart. Drops count overflow and discarded backlog. Failures count alerts that ended unsuccessfully after admission. Retries count additional HTTP attempts.
