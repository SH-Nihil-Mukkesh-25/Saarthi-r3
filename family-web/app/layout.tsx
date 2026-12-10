import type { Metadata } from "next";
import type { ReactNode } from "react";
import { Shell } from "@/components/shell";
import { ParentsProvider } from "@/lib/parents-context";
import "./globals.css";

export const metadata: Metadata = {
  title: "Saarthi for Family",
  description: "How your parent's day is going, from Saarthi's summaries. No messages, no screens.",
  robots: { index: false, follow: false },
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="en">
      <body>
        <ParentsProvider>
          <Shell>{children}</Shell>
        </ParentsProvider>
      </body>
    </html>
  );
}
