# UITMerch Frontend

React 18 + TypeScript + Vite SPA. Backend must include migrations through V41 and the campaign context APIs described in [backend README](../backend/README.md).

## Local development

```bash
npm ci
cp .env.example .env.local
npm run dev
```

Open `http://localhost:5173`. Leave `VITE_API_BASE_URL` empty and set `API_PROXY_TARGET=http://localhost:8080` in `.env.local`. Vite forwards same-origin `/api/...` requests to that backend; use port 8081 in the proxy target if needed. The local proxy removes Origin only for matching loopback frontend requests and preserves foreign origins and cross-site metadata. Optional Supabase public URL/anon key and existing bucket names enable image uploads. Missing storage configuration leaves browsing available and shows an error when uploading. Never put server credentials in `VITE_*`.

Start the backend with `docker compose up -d --build` from the repository root. This includes PostgreSQL and Mailpit, with no private credentials. Read OTP/email at `http://localhost:8025`. Backend developers can alternatively use `./mvnw spring-boot:run -Dspring-boot.run.profiles=local` from `backend/` for disposable H2. FE selects a backend URL, not a Spring profile. Restart Vite after changing `.env.local`.

See the [Vietnamese environment guide](../docs/PROFILE_USAGE.md) for `local`, `docker`, production and separate automated tests.

## Routes and features

| Route | Access | Behavior |
|---|---|---|
| `/merch`, `/merch/:id` | Public | Catalog, ordinary checkout, restock CTA and active campaign link |
| `/organization`, `/organization/:id` | Public | Organization discovery and customer follow |
| `/events`, `/event/:id` | Public | Events and event details |
| `/auth` | Public | Login, registration, OTP and reset |
| `/campaigns`, `/campaigns/:id` | Public | Campaign discovery; customers reserve real variants |
| `/guest-orders` | Guest | Email/receipt tracking and emailed pickup receipt exchange |
| `/cart`, `/wishlist`, `/orders`, `/orders/:id` | Customer | Checkout, order history, campaign context and READY pickup QR |
| `/restock-subscriptions`, `/following`, `/reservations` | Customer | Subscriptions, preferences and campaign reservations |
| `/organizer?orgId=…&tab=analytics` | Organizer | Date-filtered metrics and tables |
| `/organizer?orgId=…&tab=campaigns` | Organizer | Create, inspect and cancel campaigns |
| `/organizer?orgId=…&tab=scanner` | Organizer | Camera/manual credential verification, then explicit check-in |
| `/admin` | Admin | Organization approvals and user roles |

Primary navigation contains Home, Merch, Organizations and Events. Preorder campaigns have a dedicated spotlight below the homepage introduction and a compact banner in the catalog. Customer reservations remain accessible through the account menu. See the [preorder placement review](../docs/reviews/2026-10-02-preorder-placement.md) for screenshots and validation.

The account-menu **Tra cứu đơn khách** shortcut is shown only for `ORGANIZER`, on desktop and mobile. Guests see the login/register action and customers use **Đơn hàng của tôi**. Direct guest order links from checkout and emailed pickup receipts still use `/guest-orders`. See the [account menu role review](../docs/reviews/2026-10-02-account-menu-roles.md).

## State and retry behavior

`api/client.ts` coordinates one refresh per tab and uses Web Locks across tabs, with a storage lease fallback. Logout/account changes clear private queries, session cache, cart and reservation intents. Failed authorization clears the current session; network failure preserves it. Protected requests retry once after refresh; ambiguous checkout/network failures are not automatically replayed.

React Query keys include user/org for the new feature data. Older catalog/dashboard views still use existing state/cache. Notification REST records are authoritative; SSE reconnect reloads records/counts, follows rotated tokens and invalidates matching domains. Opening the panel does not mark all notifications read.

Reservation intents freeze request ID and payload in user-scoped sessionStorage for an explicit retry after ambiguous failure or reload. Pickup tokens and guest receipt credentials stay in component memory; receipt query parameters are stripped after initialization. Issuing a new pickup token invalidates the old one on the server. Camera denial leaves manual input available.

## Tests and production build

```bash
npm test
npm run build
npx playwright install --with-deps chromium
npm run test:e2e
```

Vitest covers auth races, adapters, SSE lifecycle and component behavior. Playwright starts Vite on port 5189 and intercepts API calls with contract fixtures; it does not send test orders to production. To use an already installed Chromium, set `PLAYWRIGHT_CHROMIUM_EXECUTABLE` to its executable path. See [validation](../docs/reviews/2026-10-02-frontend-validation.md) for results and integration limits.

## Vercel

Use project root `frontend`, build `npm run build`, output `dist`, install `npm ci`. `vercel.json` rewrites deep links to the SPA and proxies `/api/:path*` to `https://uitmerch-backend.onrender.com/api/:path*`.

The API client uses `VITE_API_BASE_URL` under `npm run dev`. Built production clients use same-origin `/api/...` requests and ignore this variable for API routing. Frontend Vite modes and backend Spring profiles are independent.

A preview deployment using the current rewrite calls production. Run integration checks against the local Docker backend via Vite. Production CORS must list exact HTTPS frontend origins. Deploy the compatible backend before enabling dependent frontend routes. Docker uses AI/storage substitutes; real upload and AI checks need the relevant external credentials.
