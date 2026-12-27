# ProjectFlow frontend

React and TypeScript, built with Vite. Needs Node 24 and the backend on port 8080.

```bash
npm ci
npm run dev        # http://localhost:5173, proxies /api to the backend
npm run build      # type check and production build into dist/
npm run lint
npm test           # Vitest and Testing Library
```

`API_TARGET=http://host:port npm run dev` points the proxy elsewhere.
Safari may reject `Secure` cookies on `http://localhost`: start the backend with `COOKIE_SECURE=false`
for local development only.

## Design notes

- **Tokens:** the access token is held in memory and the refresh token in an `HttpOnly` cookie. This keeps
  tokens out of web storage, but it does not make XSS harmless: injected script can still act as the user
  while the page is open.
- **Refresh:** one refresh at a time (shared promise, plus a Web Lock across tabs), because reusing a rotated
  token ends the session.
- **Roles:** unavailable actions are hidden or disabled with a reason. This is convenience only; the API
  enforces access, and a `403` or `409` triggers a refetch.
- **Live updates:** SSE read through `fetch`, so the token travels in a header. Reconnects use exponential
  backoff with jitter, and every reconnect refetches. A Refresh button is the manual fallback.
- **Server is the source of truth:** events carry no state and the UI makes no optimistic updates.
- **Graph:** a longest-path layered layout in plain SVG. It does not minimize edge crossings.
- **Production:** the Dockerfile serves `dist/` with nginx and proxies `/api` from the same origin
  (`BACKEND_URL` sets the target). Event streams are unbuffered.

## Not included

Removing members (there is no member list endpoint), assigning tasks to other people,
editing or deleting tasks, and a history view.
