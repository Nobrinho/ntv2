---
name: frontend-and-deploy-checklist
description: >-
  Use this skill before deploying a web app, auditing performance/security,
  reviewing React event handlers, or checking accessibility and legal compliance
  on a newly built site.
---

# Frontend, Performance & Pre-Deploy Checklist

Run this checklist before shipping any web application to production.

## 1. Security & Pre-Deploy (9 Checks)
1. **Own Data Only (IDOR):** Enforce ownership checks on every resource query/mutation (`403 Forbidden` for other users' IDs); prefer UUIDs over sequential integer IDs.
2. **Reset Links:** Make password/magic reset tokens single-use and short-lived (e.g., 30 minutes).
3. **Input Sanitization:** Validate and sanitize all user inputs server-side before processing or persisting.
4. **CORS / Who Can Call:** Restrict API CORS origins to trusted domains—never leave `*` open on authenticated endpoints.
5. **Rate Limits:** Apply per-IP/per-user rate limiting on auth, form, and API endpoints.
6. **Error Screens:** Show clean user-facing error states; never leak stack traces or raw DB errors.
7. **Database Indexes:** Index high-traffic lookup/filter columns (`email`, `user_id`, foreign keys).
8. **Logs + Alerts:** Emit structured logs and configure alerts for 5xx spikes and critical failures.
9. **Rollback Plan:** Maintain a fast Blue/Green or instant version rollback path.

## 2. Performance Fixes (6 Root Causes)
1. **Too many queries (N+1):** Batch queries, use `JOIN`s, or add caching.
2. **One slow query:** Add indexes, select only needed columns, and paginate results.
3. **Huge responses:** Enable compression (`gzip`/`brotli`), trim unused fields, or stream responses.
4. **Slow work inside a request:** Offload emails, exports, and heavy jobs to a queue/background worker with an **idempotency key** so retries don't duplicate actions.
5. **Users far from the server:** Use edge caching, a CDN, or multi-region replicas.
6. **Heavy frontend page:** Lazy-load below-the-fold routes/components, ship less JavaScript, and compress/resize images.

## 3. Publish, Accessibility & Compliance
1. **Legal Pages:** Privacy Policy, Terms & Conditions, Cookie Policy, and Refund Policy (if selling/subscribing) present and accurate.
2. **Consent & Data Audit:** Capture cookie/form consent where required, audit all collected user data, and audit third-party embeds.
3. **Alt Text & Contrast:** Verify descriptive `alt` attributes and WCAG contrast ratios.
4. **Keyboard & Motion Accessibility:** Full `Tab` navigation, clear `:focus-visible` rings, clear button labels, and `@media (prefers-reduced-motion: reduce)` support.
5. **No Fake Content & Copyright:** Remove placeholder/fake reviews, unsupported claims, dummy business details, and unverified copyrighted assets.

## 4. React Guardrails
- Never invoke handlers directly in JSX props:
  - ❌ `onClick={deleteUser(id)}` (runs immediately during render, causing data loss or *"Too many re-renders"*)
  - ✅ `onClick={() => deleteUser(id)}` (when passing arguments)
  - ✅ `onClick={handleSave}` (no parentheses when no arguments are needed)

## 5. Twenty App Launch Security Checks
1. **Hide API keys** (never expose secrets in client bundles or `NEXT_PUBLIC_`/`VITE_` env vars).
2. **Enable RLS** (Row-Level Security on database tables).
3. **Test IDOR attacks** & **Test record access / user isolation** (verify users cannot access/mutate other users' IDs).
4. **Scan Git secrets** (check commit history and `.gitignore` for leaked `.env`/keys).
5. **Lock admin routes** & **Block unauthenticated routes** (enforce auth & role checks server-side).
6. **Rate limit APIs** (protect auth, AI, and mutation endpoints).
7. **Lock storage buckets** (restrict public read/write on S3/Supabase/Firebase buckets).
8. **Validate all inputs** & **Test SQL injection** (parameterized queries + schema validation).
9. **Remove sensitive logs** (never log tokens, passwords, or PII in production).
10. **Block field tampering** (whitelist allowed fields on `POST`/`PATCH`—never blindly spread `req.body` into DB updates).
11. **Restrict file uploads** (validate MIME type, extension, size, and store outside executable paths).
12. **Secure server logic** (never trust client-computed prices, roles, or quotas).
13. **Trim API responses** (never return password hashes, internal flags, or excess user fields).
14. **Secure auth sessions** (`HttpOnly`, `Secure`, `SameSite` cookies, proper expiration/rotation).
15. **Scan dependencies** (`npm audit` / Dependabot for known CVEs).
16. **Attack your own app** (run an adversarial pass before launch).

## 6. SEO, AEO & GEO Discoverability
Optimize newly launched sites for all three discovery channels:
- **SEO (Search Engine Optimization):** Fast LCP, clean semantic HTML, complete product/service pages, metadata (`title`, `description`, OpenGraph), and authoritative backlinks.
- **AEO (Answer Engine Optimization):** Direct, structured answers for featured snippets and AI Overviews—include clear **FAQ** sections, comparison tables (*"best X for Y"*), and `Schema.org` structured data.
- **GEO (Generative Engine Optimization):** Build brand/product authority where LLMs learn (reviews, forums, specialist lists, public docs/`llms.txt`) so AI assistants recommend your product by name.
