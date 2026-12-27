# ImportFlow — CRM Bulk CSV Import Platform Frontend

Modern React + TypeScript frontend for the `import-api` Spring Boot bulk CSV import platform.

## Tech Stack

- **React 19** + **TypeScript** (strict mode, zero `any`)
- **Vite** (dev server with `/api` proxy to `http://localhost:8081`, production bundling)
- **Mantine UI** (`@mantine/core`, `@mantine/dropzone`, `@mantine/notifications`, `@mantine/hooks`)
- **TanStack Query** (server-state caching, controlled status polling, mutation invalidation)
- **React Router** (lazy-loaded routes + JWT route guards)
- **Axios** (centralized HTTP client, JWT bearer interceptor, 401 session handling)
- **Zustand** (lightweight JWT session state)
- **PapaParse** (streaming CSV header & 15-row preview without loading 50 MB files into memory)
- **Lucide React** (icons)

## Folder Structure

```text
frontend/
  docs/
    API_INTEGRATION.md      # Verified backend API contracts & documented gaps
  src/
    api/                    # Axios client & typed API modules (auth, imports, mappings)
    components/
      common/               # StatusBadge, JobProgressBar, Loading/Error/Empty states
      layout/               # AppShellLayout (responsive sidebar, breadcrumbs, user menu)
    hooks/                  # TanStack Query hooks with controlled polling
    pages/                  # Dashboard, Import Wizard, Jobs, Job Details, Failed Jobs, Mappings, Settings, Auth
    routes/                 # ProtectedRoute guard
    stores/                 # Zustand authStore with JWT expiration check
    styles/                 # Mantine theme & global CSS
    test/                   # Vitest unit & component tests
    types/                  # Backend DTO TypeScript definitions
    utils/                  # Error parser, formatters, streaming CSV preview
  .env.example
  Dockerfile                # Multi-stage Node build + Nginx SPA server
  nginx.conf
  vite.config.ts
```

## Environment Variables

Copy `.env.example` to `.env`:

```env
# Leave empty in local dev to use Vite's /api proxy to http://localhost:8081
# Set to your backend origin in staging/production when CORS is configured
VITE_API_BASE_URL=
VITE_APP_ENV=development
```

> Never store AWS keys, JWT secrets, or database credentials in `VITE_*` variables.

## Commands

```bash
# Install dependencies
npm install

# Start development server (http://localhost:5173, proxies /api -> http://localhost:8081)
npm run dev

# Lint
npm run lint

# Type-check & production build
npm run build

# Run unit & component tests
npm test
```

## Docker Build

```bash
docker build -t importflow-frontend .
docker run -p 80:80 importflow-frontend
```
