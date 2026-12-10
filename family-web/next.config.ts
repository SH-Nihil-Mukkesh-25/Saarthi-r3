import type { NextConfig } from "next";

const CSP = [
  "default-src 'self'",
  // Next.js hydration uses inline scripts; dev mode also needs eval.
  `script-src 'self' 'unsafe-inline'${process.env.NODE_ENV === "development" ? " 'unsafe-eval'" : ""}`,
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data:",
  "font-src 'self'",
  "connect-src 'self'",
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "frame-ancestors 'none'",
].join("; ");

const nextConfig: NextConfig = {
  // The site never talks to the Saarthi backend from the browser: /api/* is a same-origin
  // proxy (app/api/[...path]/route.ts), so the backend needs no CORS change.
  poweredByHeader: false,
  async headers() {
    return [
      {
        source: "/(.*)",
        headers: [
          { key: "X-Content-Type-Options", value: "nosniff" },
          { key: "Referrer-Policy", value: "no-referrer" },
          { key: "X-Frame-Options", value: "DENY" },
          // Caregiver tokens live in localStorage, so scripts may come only from this site and
          // the page may connect only to this site (its own /api proxy).
          { key: "Content-Security-Policy", value: CSP },
        ],
      },
    ];
  },
};

export default nextConfig;
