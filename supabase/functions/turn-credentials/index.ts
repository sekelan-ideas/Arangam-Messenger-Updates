// Sangam short-lived TURN credentials (Supabase Edge Function).
//
// One-time setup:
//   Supabase -> Edge Functions -> turn-credentials -> Code -> paste this file -> Deploy.
//   Keep JWT verification ON (only signed-in users may request TURN credentials).
//
// Supported free TURN providers (configure via Supabase Project Secrets, NEVER hardcode):
//   Option A — Cloudflare Calls TURN (1 TB/month free):
//     CLOUDFLARE_TURN_KEY_ID     = <your Cloudflare TURN key ID>
//     CLOUDFLARE_TURN_API_TOKEN  = <your Cloudflare TURN API token>
//   Option B — Generic TURN REST / coturn / Metered.ca (50 GB/month free):
//     TURN_URLS                  = comma-separated URLs (e.g. "turn:a.relay.metered.ca:80,turns:a.relay.metered.ca:443?transport=tcp")
//     TURN_SECRET                = shared HMAC-SHA1 static-auth-secret (mints 1-hour ephemeral credentials)
//       OR
//     TURN_USERNAME + TURN_CREDENTIAL

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const DEFAULT_STUN_SERVERS = [
  { urls: "stun:stun.l.google.com:19302" },
  { urls: "stun:stun1.l.google.com:19302" },
  { urls: "stun:stun.cloudflare.com:3478" },
];

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

async function hmacSha1Base64(secret: string, message: string): Promise<string> {
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    enc.encode(secret),
    { name: "HMAC", hash: "SHA-1" },
    false,
    ["sign"],
  );
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", key, enc.encode(message)));
  let bin = "";
  for (let i = 0; i < sig.length; i++) bin += String.fromCharCode(sig[i]);
  return btoa(bin);
}

export async function handleTurnCredentials(req: Request, admin: any): Promise<Response> {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: CORS_HEADERS });
  }

  const json = (payload: Record<string, unknown>, status = 200) =>
    new Response(JSON.stringify(payload), {
      status,
      headers: { ...CORS_HEADERS, "Content-Type": "application/json" },
    });

  try {
    const authHeader = req.headers.get("authorization") || req.headers.get("Authorization") || "";
    const jwt = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
    if (!jwt) return json({ error: "unauthorized" }, 401);

    const { data: userData, error: userErr } = await admin.auth.getUser(jwt);
    const uid = userData?.user?.id;
    if (userErr || !uid) return json({ error: "unauthorized" }, 401);

    const iceServers: Array<Record<string, unknown>> = [...DEFAULT_STUN_SERVERS];

    // Option A: Cloudflare Calls TURN (short-lived 1-hour credentials)
    const cfKeyId = (typeof Deno !== "undefined" ? Deno.env.get("CLOUDFLARE_TURN_KEY_ID") : "") || "";
    const cfToken = (typeof Deno !== "undefined" ? Deno.env.get("CLOUDFLARE_TURN_API_TOKEN") : "") || "";
    if (cfKeyId && cfToken) {
      const cfRes = await fetch(
        `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(cfKeyId)}/credentials/generate-ice-servers`,
        {
          method: "POST",
          headers: {
            Authorization: `Bearer ${cfToken}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify({ ttl: 3600 }),
        },
      );
      if (cfRes.ok) {
        const cfData = await cfRes.json();
        if (Array.isArray(cfData?.iceServers)) {
          iceServers.push(...cfData.iceServers);
          return json({ iceServers, ttl: 3600, provider: "cloudflare" }, 200);
        }
      }
    }

    // Option B: TURN REST HMAC-SHA1 short-lived credentials (coturn) or static TURN credentials
    const turnUrlsRaw = (typeof Deno !== "undefined" ? Deno.env.get("TURN_URLS") : "") || "";
    const turnUrls = turnUrlsRaw.split(",").map((s) => s.trim()).filter(Boolean);
    if (turnUrls.length > 0) {
      const turnSecret = (typeof Deno !== "undefined" ? Deno.env.get("TURN_SECRET") : "") || "";
      if (turnSecret) {
        const expiresAt = Math.floor(Date.now() / 1000) + 3600;
        const username = `${expiresAt}:${uid.slice(0, 8)}`;
        const credential = await hmacSha1Base64(turnSecret, username);
        iceServers.push({ urls: turnUrls, username, credential });
        return json({ iceServers, ttl: 3600, provider: "turn-rest" }, 200);
      }
      const turnUser = (typeof Deno !== "undefined" ? Deno.env.get("TURN_USERNAME") : "") || "";
      const turnCred = (typeof Deno !== "undefined" ? Deno.env.get("TURN_CREDENTIAL") : "") || "";
      if (turnUser && turnCred) {
        iceServers.push({ urls: turnUrls, username: turnUser, credential: turnCred });
        return json({ iceServers, ttl: 3600, provider: "turn-configured" }, 200);
      }
    }

    return json({ iceServers, ttl: 3600, provider: "stun-only" }, 200);
  } catch (_e) {
    return json({ iceServers: DEFAULT_STUN_SERVERS, ttl: 300, provider: "stun-fallback" }, 200);
  }
}

if (typeof Deno !== "undefined" && typeof Deno.serve === "function") {
  Deno.serve(async (req: Request) => {
    const admin = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    );
    return await handleTurnCredentials(req, admin);
  });
}
