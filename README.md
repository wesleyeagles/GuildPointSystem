# Guild Points System

> 🇧🇷 [Versão em português](README.pt-BR.md)

A full-stack web app that runs the points economy of a guild in *RF Online*: members earn points from events, spend them in real-time auctions, and every sensitive action leaves an audit trail. It is used in production by an active guild.

**Live:** https://blacklist.guildsystem.com.br

| Layer | Stack |
|---|---|
| Backend | Java 21, Spring Boot 3, Spring Security, Spring Data JPA, Flyway |
| Database | PostgreSQL 16 (140+ versioned migrations) |
| Realtime | WebSocket (STOMP over SockJS) |
| Frontend | React 19, TypeScript, Vite, React Query, SCSS, Vitest |
| Ops | Docker / Docker Compose, GitHub Actions, Coolify (API), Vercel (frontend), Prometheus metrics |

## What it does

- **Members and hierarchy** — registration with e-mail/password or Discord, approval flow, four roles (`MEMBRO < MODERADOR < ADMINISTRADOR < LIDER`).
- **Points ledger** — event rewards, manual adjustments, per-member balances and history.
- **Auctions** — real-time bidding with available-balance checks, tie-breaks, bid cancellation and delivery tracking. Concurrent bids are serialized on the auction row lock so balances stay consistent.
- **Audit log** — every important action (points adjusted, auction created/closed/cancelled, events claimed/denied, …) is stored with actor, target, a JSON payload and a timestamp, and can be filtered by admins.
- **Game integrations** — endpoints consumed by in-game tooling (character/quest/equipment status, events, auctions).

## Authentication and security design

- **Stateless auth with JWT.** Tokens are HMAC-signed, expire after 24 h and are renewed while the member is active (`POST /api/auth/refresh`). An `auth_time` claim keeps the original login time across renewals, so a session can never be stretched past a configurable maximum (30 days by default) without logging in again.
- **Discord OAuth2** login (Spring Security OAuth2 client, enabled with the `discord` profile) next to e-mail/password.
- **Role-based authorization** enforced on the server (`isAtLeast(role)` checks and method/request-level rules); the frontend only mirrors it.
- **Fail-closed secrets.** `JWT_SECRET` has no default value: the application refuses to start without it, and the key must be at least 256 bits. Secrets are read from environment variables or a git-ignored `.env`.
- **Operational endpoints are protected.** `/actuator/health` is public, `/actuator/metrics` requires an admin/leader token, and `/actuator/prometheus` requires a dedicated static bearer token (closed when unset).
- **Configurable CORS** per environment (`CORS_ORIGINS`).

## Architecture

```
React SPA (Vercel) ──REST + STOMP/WebSocket──▶ Spring Boot API (Docker, Coolify)
                                                   │
                                      Flyway ──▶ PostgreSQL 16
                                                   │
                         Discord OAuth2 / Discord bot ◀┘   Prometheus scrape (token-protected)
```

The backend is organized by feature (`auth`, `auction`, `points`, `event`, `log`, `member`, `quest`, …), each with its own controller / service / repository / entity layers. Schema changes only happen through Flyway migrations in `backend/src/main/resources/db/migration`.

## Quality

- ~80 backend test classes (≈500 test methods), covering auctions (bids, cancellation, drafts), rotation, party queue, event logic and JWT handling.
- Frontend unit tests with Vitest.
- CI on every push and pull request ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)): backend `mvn verify` with a PostgreSQL 16 service container, plus frontend build and tests.
- A written specification is the source of truth for business rules: [`especificacao-guild-points-rf-online.md`](especificacao-guild-points-rf-online.md) (Portuguese).

## Running locally

Requirements: Node.js 20+, JDK 21, Docker (for PostgreSQL).

```bash
# 1. PostgreSQL + backend (http://localhost:8080)
./scripts/start-backend.sh

# 2. Frontend (http://localhost:5173)
./scripts/start-frontend.sh
```

`start-backend.sh` sets a local-only `JWT_SECRET`. If you run the backend another way (IDE, `./mvnw spring-boot:run`), create `backend/.env` with at least:

```properties
JWT_SECRET=<at-least-32-random-bytes>   # e.g. openssl rand -base64 48
```

Tests:

```bash
cd backend && ./mvnw test
cd frontend && npm run test
```

### Environment variables

| Variable | Description |
|---|---|
| `JWT_SECRET` | **Required.** JWT signing key (≥ 256 bits) |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | PostgreSQL connection (defaults target the local Docker database) |
| `CORS_ORIGINS` | Allowed origins (default: `http://localhost:5173`) |
| `DISCORD_CLIENT_ID` / `DISCORD_CLIENT_SECRET` | Discord OAuth2 login |
| `DISCORD_BOT_TOKEN`, `DISCORD_GUILD_ID` | Optional Discord member list (empty = disabled) |
| `OAUTH_FRONTEND_URL` | Frontend URL used after the Discord login |
| `METRICS_SCRAPE_TOKEN` | Bearer token for `/actuator/prometheus` (empty = endpoint closed) |

Production deployment: [`deploy/DEPLOY.md`](deploy/DEPLOY.md).

## API

- REST: `/api` · WebSocket (STOMP): `/ws` · Health: `/actuator/health`

## Documentation

- Specification (PT): [`especificacao-guild-points-rf-online.md`](especificacao-guild-points-rf-online.md)
- Deploy guide: [`deploy/DEPLOY.md`](deploy/DEPLOY.md)
- Integration notes (quests, party calls, Discord): [`preparacao/`](preparacao/)
