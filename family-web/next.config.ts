import type { NextConfig } from "next";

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
        ],
      },
    ];
  },
};

export default nextConfig;
