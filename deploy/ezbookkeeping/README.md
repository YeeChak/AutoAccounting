# Self-host ezBookkeeping for AutoAccounting

## Start the service

On a host with Docker Compose, open this directory and initialize the deployment.

```sh
cp .env.example .env
chmod 600 .env
openssl rand -hex 32
```

Set `EBK_DOMAIN` and paste the generated value into `EBK_SECURITY_SECRET_KEY`. Keep the key stable across upgrades and store a secure copy. Use a supported, patched upstream release and pin `EBK_IMAGE_TAG` for reproducible deployments.

Point your domain at the host and configure Caddy with the actual domain and port. The backend port binds to the host loopback interface. Run Caddy on that host or provide equivalent private routing if using a proxy container.

```caddyfile
books.example.com {
    reverse_proxy 127.0.0.1:8080
}
```

```sh
docker compose up -d --wait
docker compose ps
```

To bootstrap a user, temporarily set `EBK_USER_ENABLE_REGISTER=true`, recreate the service, and register through the HTTPS site. Set it back to `false` and run `docker compose up -d` again. Restrict access at the proxy during registration if the site is publicly reachable.

If using either IP allowlist, set `EBK_SECURITY_TRUSTED_PROXY_IPS` to the immediate proxy IP as seen from the container, typically the Docker network gateway for a host proxy. Keep the proxy trust narrow, configure it to replace spoofable forwarding headers, and verify an allowed and a denied request before relying on the filters. [Upstream configuration](https://ezbookkeeping.mayswind.net/configuration/)

## Connect AutoAccounting

1. In ezBookkeeping desktop web, open **User Settings → Security** and generate an **API Token** (or mint one via CLI: `ezbookkeeping userdata user-session-new --username <user> --type api`). Note: changing the user's password revokes all existing sessions and API tokens, so generate a new token afterward.
2. In AutoAccounting, open **Recording Settings** (or tap **Server Settings** on the Home book card), choose **ezBookkeeping**, and enter the HTTPS server URL and API token in the **ezBookkeeping** section near the top.
3. Tap **Test Connection**, then **Sync Data**. Select a default account and, optionally, a default transfer subcategory.
4. Keep asset management enabled when sending transfers, assign different source and destination leaf accounts, and confirm the bill normally. For each bill type you use, create at least one visible child category. A visible **Other** subcategory gives unmapped income and expenses a fallback.
5. For screen OCR / vision recognition, trigger OCR on a single transaction detail or payment-success page rather than a multi-transaction list view.

With automatic sync enabled, AutoAccounting queues transient upload failures and retries with backoff. Manual sync leaves retries to the user. For authentication or mapping errors, correct the configuration and retry the original bill. If a transfer succeeded but its fee failed, keep the original record so the adapter can reuse the confirmed transaction ID.

If the server may have accepted an upload before the response was lost, check the remote ledger before retrying manually. The server keeps its deduplication history in memory for a limited window. A restart or an expired window can leave a retry vulnerable to duplicate entries. Use a separate ezBookkeeping user for each independent AutoAccounting database to avoid overlapping local bill IDs.

See the [Chinese troubleshooting guide](../../docs/usage.md) and the [upstream HTTP API](https://ezbookkeeping.mayswind.net/httpapi/).

## Connect an external AI agent

Generate a separate **MCP Token** under **User Settings → Security** and grant only the tools that client needs. In the client's remote MCP configuration, use Streamable HTTP with `https://books.example.com/mcp` and an `Authorization: Bearer <MCP_TOKEN>` header. Keep the MCP token in the client's secret store. A REST client can use an API token against `https://books.example.com/api/v1/`. [Upstream MCP setup](https://ezbookkeeping.mayswind.net/mcp/)

## Back up and upgrade

Stop ezBookkeeping before copying its SQLite database and storage. This example archives the two Compose volumes through the existing image.

```sh
mkdir -p backups
chmod 700 backups
stamp=$(date -u +%Y%m%dT%H%M%SZ)
docker compose stop ezbookkeeping
docker compose run --rm --no-deps -T --entrypoint tar ezbookkeeping \
  -C /ezbookkeeping -czf - data storage > "backups/ezbookkeeping-$stamp.tar.gz"
tar -tzf "backups/ezbookkeeping-$stamp.tar.gz"
docker compose up -d --wait
```

Keep the archive and a protected copy of `.env` off-host. Test restoration into a separate Compose project by extracting the archive into its data and storage volumes before starting the service. Preserve ownership as UID/GID 1000. Logs are stored in a separate persistent volume.

Before upgrading, take and verify a backup, review release notes, change `EBK_IMAGE_TAG`, then run `docker compose pull` and `docker compose up -d --wait`. Check the web UI, a connection test from AutoAccounting, and MCP if you use it. If a migration requires rollback, restore the matching pre-upgrade data, storage, and image together. [Upstream releases](https://github.com/mayswind/ezbookkeeping/releases)
