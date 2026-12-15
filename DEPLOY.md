# Deploying DevFlow

DevFlow runs as **one server**: the Spring Boot API also serves the built Vue app, on the same origin,
next to a MySQL database. Put an HTTPS reverse proxy in front of it. The Docker setup below does this for
you; [running the jar](#without-docker) works the same way.

```
browser ──HTTPS──► reverse proxy (Caddy, nginx...) ──► DevFlow :8080 (app + /api + /api/live WebSocket) ──► MySQL
```

## With Docker Compose

Needs Docker with Compose v2 on the server.

1. Copy the settings file and fill it in. `.env` holds secrets and is never committed:

   ```bash
   cp .env.example .env
   openssl rand -hex 32    # use the output for DEVFLOW_DB_PASSWORD (and the optional tokens)
   ```

   | Setting | What to put |
   | ------- | ----------- |
   | `DEVFLOW_DB_PASSWORD` | A long random password for the database |
   | `DEVFLOW_PUBLIC_URL` | The address people open, e.g. `https://devflow.example.com` |
   | `DEVFLOW_ADMIN_EMAIL`, `DEVFLOW_ADMIN_PASSWORD` | The first admin (10 to 64 characters). Remove them after signing in |
   | `DEVFLOW_SECURE_COOKIES` | Keep `true` behind HTTPS (the `prod` profile refuses to start otherwise) |
   | `DEVFLOW_DB_MIGRATE` | `true` only for a start that should create or change the tables (the first one, an upgrade), after a backup; then back to `false` |
   | `DEVFLOW_GITHUB_WEBHOOK_SECRET`, `DEVFLOW_DEPLOY_TOKEN` | Optional, see [Git integration](#github-integration) and [deployment reporting](#reporting-deployments-from-ci) |

2. Build and start:

   ```bash
   DEVFLOW_DB_MIGRATE=true docker compose up -d --build   # first start: create the tables
   docker compose logs -f app          # wait for "Started DevflowApplication"
   curl http://127.0.0.1:8080/api/health   # {"status":"up","environment":"prod"}
   ```

   The database starts empty (the `prod` profile: no demo data; the demo profile is refused). In `prod`,
   Flyway changes the database only on a start with `DEVFLOW_DB_MIGRATE=true`; any other start only
   validates, and stops if a migration (schema or data) hasn't been applied. The value stays in the
   container's settings, so afterwards set it back to `false` and run `docker compose up -d` again. The
   `prod` profile also refuses to start without its own database settings and password, secure cookies
   and an `https://` `DEVFLOW_PUBLIC_URL`
   (see [docs/environments/production-readiness.md](docs/environments/production-readiness.md)).

3. Point the reverse proxy at `127.0.0.1:8080` (the port is only published to the server itself).

### Reverse proxy

The proxy must serve HTTPS, pass the `X-Forwarded-*` headers, and let the WebSocket at `/api/live`
upgrade and stay open (the API pings every 25 seconds).

**Caddy** (gets HTTPS certificates by itself; does all of the above by default):

```
devflow.example.com {
    reverse_proxy 127.0.0.1:8080
}
```

**nginx**:

```nginx
server {
    listen 443 ssl;
    server_name devflow.example.com;
    # ssl_certificate / ssl_certificate_key ...

    client_max_body_size 70m;            # evidence uploads (6 files of up to 10 MB)

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host $host;
        proxy_set_header X-Forwarded-Port $server_port;
    }

    location /api/live {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host $host;
        proxy_set_header X-Forwarded-Port $server_port;
        proxy_read_timeout 120s;
    }
}
```

### Upgrading

```bash
git pull
# back up first (below), then: migrations run on this start only; everyone signs in again (sessions are in memory)
DEVFLOW_DB_MIGRATE=true docker compose up -d --build
```

### Backups

The data is in the `devflow-db` volume. A nightly dump is enough to start with:

```bash
docker compose exec db sh -c 'mysqldump -u devflow -p"$MYSQL_PASSWORD" --single-transaction devflow' > devflow-$(date +%F).sql
```

## Without Docker

Needs Java 21, Node 22 and MySQL 8.4 (create the database and user as in [backend/README.md](backend/README.md)).

```bash
npm ci && npm run build                          # the app, into dist/
cd backend && ./mvnw package -DskipTests         # the API, into target/devflow-backend-0.1.0.jar

DEVFLOW_STATIC_DIR=/path/to/devflow/dist \
SPRING_PROFILES_ACTIVE=prod DEVFLOW_DB_MIGRATE=true \
DEVFLOW_DB_HOST=localhost DEVFLOW_DB_NAME=devflow DEVFLOW_DB_USER=devflow \
DEVFLOW_DB_PASSWORD=... DEVFLOW_SECURE_COOKIES=true DEVFLOW_CORS_ORIGINS=https://devflow.example.com \
DEVFLOW_ADMIN_EMAIL=... DEVFLOW_ADMIN_PASSWORD=... \
java -jar target/devflow-backend-0.1.0.jar
```

It listens on `127.0.0.1:8080`; put the reverse proxy above in front of it. Every setting is listed in
[backend/README.md](backend/README.md#settings).

## GitHub integration

Commits and pull requests that mention a task key (`WEB-142` in a commit message, PR title or description,
or `web-142` in a branch name) are linked to that task. They show in the task's details and on the
Releases page, live.

1. Set `DEVFLOW_GITHUB_WEBHOOK_SECRET` to a random value of at least 20 characters and restart.
2. In the GitHub repository: **Settings → Webhooks → Add webhook**
   - Payload URL: `https://devflow.example.com/api/integrations/github`
   - Content type: `application/json`
   - Secret: the same value
   - Events: **Pushes** and **Pull requests**
3. GitHub sends a ping; the webhook's "Recent deliveries" should show a 200.

Deliveries without the right signature get a 401. Without a secret configured, the endpoint answers 404.

## Reporting deployments from CI

When your pipeline deploys, it can tell DevFlow, so the Releases page shows the deployment and a successful
production deployment marks the release as released.

1. Set `DEVFLOW_DEPLOY_TOKEN` (at least 20 characters), restart, and store the same value as a CI secret.
2. After deploying, call (the release must exist on the Releases page; `v2.14.0` and `2.14.0` both match it).
   `environment` is `development`, `staging`, `uat` or `production`; report each one, and the Delivery page
   shows where every task is:

```bash
curl -fsS -X POST https://devflow.example.com/api/integrations/deployments \
  -H "Authorization: Bearer $DEVFLOW_DEPLOY_TOKEN" -H "Content-Type: application/json" \
  -d '{"project": "WEB", "version": "2.14.0", "environment": "production", "status": "succeeded",
       "commitSha": "'"$GITHUB_SHA"'", "url": "https://portal.example.com"}'
```

In GitHub Actions, as a step after your deploy step:

```yaml
- name: Report the deployment to DevFlow
  run: |
    curl -fsS -X POST "$DEVFLOW_URL/api/integrations/deployments" \
      -H "Authorization: Bearer $DEVFLOW_DEPLOY_TOKEN" -H "Content-Type: application/json" \
      -d "{\"project\": \"WEB\", \"version\": \"${GITHUB_REF_NAME}\", \"environment\": \"production\", \"commitSha\": \"${GITHUB_SHA}\"}"
  env:
    DEVFLOW_URL: https://devflow.example.com
    DEVFLOW_DEPLOY_TOKEN: ${{ secrets.DEVFLOW_DEPLOY_TOKEN }}
```

## Production checklist

- [ ] HTTPS in front, `DEVFLOW_SECURE_COOKIES=true`
- [ ] `DEVFLOW_PUBLIC_URL` (Compose) or `DEVFLOW_CORS_ORIGINS` (jar) is the exact public address
- [ ] The `prod` profile (the demo accounts' password is public)
- [ ] Your own `DEVFLOW_DB_PASSWORD`; the first admin's settings removed after signing in
- [ ] `/api/health` watched by your uptime check or load balancer
- [ ] Database backups
- [ ] One DevFlow instance: sessions, live connections and the sign-in throttle are kept in its memory
