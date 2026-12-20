#!/usr/bin/env node
/**
 * Comprehensive Verification Suite (Items A-H):
 * 1. Icon assets: build/icon.ico, build/icon.png, build/appx/*.png MUST exist; main.js keeps setAppUserModelId
 * 2. DPAPI session storage: session stored ONLY in window.sangamVault (never localStorage), signOut clears sangam_win_* except theme
 * 3. QR pairing: 2-min expiry, auto-rotation, 6-digit pairing code, stops polling when login hidden; Android confirmation dialog + expiry refusal
 * 4. Call-signal forgery: signal built with an unknown attacker identity key MUST be rejected on Windows & Android (trusted peer key enforced)
 * 5. Encrypted document (t="d") AES-256-GCM round-trip & tamper rejection
 * 6. Incoming call desktop Notification respects blockedUsers & mutedChats
 * 7. Store packaging & uninstall: deleteAppDataOnUninstall: true; build_msix.ps1 & AppxManifest.xml.template removed; ENCRYPTION_VERIFIED = false
 * 8. Old chats pre-link label ("Sent before this device was linked")
 */
const assert = require("assert");
const fs = require("fs");
const path = require("path");
const vm = require("vm");
const crypto = require("crypto");

const root = process.cwd();
const isRepoRoot = fs.existsSync(path.join(root, "windows/app/app.js"));
const winRoot = isRepoRoot ? path.join(root, "windows") : root;
const winApp = path.join(winRoot, "app/app.js");
const winCfg = path.join(winRoot, "app/config.js");
const winMain = path.join(winRoot, "main.js");
const winBuilderCfg = path.join(winRoot, "electron-builder.config.js");

const appSrc = fs.readFileSync(winApp, "utf8");
const cfgSrc = fs.readFileSync(winCfg, "utf8");
const mainSrc = fs.readFileSync(winMain, "utf8");
const builderSrc = fs.readFileSync(winBuilderCfg, "utf8");

function makeSandbox() {
  const notifications = [];
  const vaultData = { keys: null, session: null };
  const lsMap = {};
  const els = {};
  function FakeNotification(title, opts) {
    notifications.push({ title, opts });
    this.onclick = null;
  }
  FakeNotification.permission = "granted";
  const makeEl = (id) => {
    const classes = new Set(id === "screenWorkspace" ? ["hidden"] : []);
    return {
      id,
      classList: {
        add(c) { classes.add(c); },
        remove(c) { classes.delete(c); },
        toggle(c, f) { if (f === undefined) { classes.has(c) ? classes.delete(c) : classes.add(c); } else if (f) classes.add(c); else classes.delete(c); },
        contains(c) { return classes.has(c); }
      },
      addEventListener() {},
      querySelector() { return null; },
      querySelectorAll() { return []; },
      appendChild() {},
      setAttribute() {},
      getAttribute() { return ""; },
      getContext() { return { fillStyle: "", strokeStyle: "", lineWidth: 1, fillRect() {}, strokeRect() {}, beginPath() {}, roundRect() {}, fill() {} }; },
      focus() {},
      select() {},
      checked: true,
      width: 210,
      height: 210,
      style: {},
      dataset: {},
      innerHTML: "",
      textContent: "",
      value: ""
    };
  };
  let fetchCalls = 0;
  const sandbox = {
    console, setTimeout, clearTimeout, setInterval, clearInterval,
    Uint8Array, Int8Array, Uint16Array, Uint32Array, ArrayBuffer, DataView,
    TextEncoder, TextDecoder, Buffer, URL, URLSearchParams,
    atob: (s) => Buffer.from(s, "base64").toString("binary"),
    btoa: (s) => Buffer.from(s, "binary").toString("base64"),
    crypto: crypto.webcrypto,
    Notification: FakeNotification,
    sangamVault: {
      read: async () => vaultData.keys,
      write: async (d) => { vaultData.keys = d; return true; },
      readSession: async () => vaultData.session,
      writeSession: async (d) => { vaultData.session = d; return true; },
      clearSession: async () => { vaultData.session = null; return true; }
    },
    fetch: async () => { fetchCalls++; return { ok: false, status: 404, json: async () => ({}), text: async () => "" }; },
    localStorage: {
      get length() { return Object.keys(lsMap).length; },
      key(i) { return Object.keys(lsMap)[i] || null; },
      getItem(k) { return Object.prototype.hasOwnProperty.call(lsMap, k) ? lsMap[k] : null; },
      setItem(k, v) { lsMap[k] = String(v); },
      removeItem(k) { delete lsMap[k]; }
    },
    document: {
      getElementById(id) { if (!els[id]) els[id] = makeEl(id); return els[id]; },
      querySelector: () => makeEl("q"),
      querySelectorAll: () => [],
      createElement: () => makeEl("c"),
      addEventListener() {},
      body: makeEl("body"),
      documentElement: makeEl("html")
    },
    addEventListener() {},
    removeEventListener() {},
    focus() {},
    window: null
  };
  sandbox.window = sandbox;
  sandbox.__SANGAM_TEST_MODE__ = true;
  sandbox.SANGAM_CONFIG = { supabaseUrl: "https://example.supabase.co", supabaseAnonKey: "anon", ENCRYPTION_VERIFIED: false };
  vm.createContext(sandbox);
  vm.runInContext(appSrc, sandbox, { filename: "app.js" });
  return { sandbox, notifications, vaultData, lsMap, els, getFetchCalls: () => fetchCalls, resetFetchCalls: () => { fetchCalls = 0; } };
}

(async () => {
  // [1/8] Icon assets & setAppUserModelId
  for (const rel of [
    "build/icon.ico", "build/icon.png",
    "build/appx/StoreLogo.png", "build/appx/Square44x44Logo.png",
    "build/appx/Square150x150Logo.png", "build/appx/Wide310x150Logo.png"
  ]) {
    const fp = path.join(winRoot, rel);
    assert(fs.existsSync(fp) && fs.statSync(fp).size > 100, `Missing icon asset: ${rel}`);
  }
  assert(mainSrc.includes("app.setAppUserModelId("), "main.js must keep app.setAppUserModelId");
  console.log("  PASS [1/8] build/icon.ico, build/icon.png, build/appx/* & setAppUserModelId verified");

  // [2/8] DPAPI-only session storage & clean Sign Out
  const { sandbox, notifications, vaultData, lsMap, els, getFetchCalls, resetFetchCalls } = makeSandbox();
  const hooks = sandbox.SangamTestHooks;
  lsMap["sangam_win_theme"] = "dark";
  lsMap["sangam_win_outbox"] = '{"m1":"hello"}';
  await hooks.activateDesktopSession({ access_token: "tok-123", refresh_token: "ref-456", user: { id: "u1" } }, { persist: true });
  assert.strictEqual(lsMap["sangam_win_session"], undefined, "Session MUST NOT be saved in localStorage!");
  assert.strictEqual(vaultData.session?.access_token, "tok-123", "Session MUST be saved in DPAPI vault!");
  await hooks.signOutDesktop();
  assert.strictEqual(vaultData.session, null, "Sign out must clear DPAPI session vault");
  assert.strictEqual(lsMap["sangam_win_outbox"], undefined, "Sign out must clear sangam_win_* keys");
  assert.strictEqual(lsMap["sangam_win_theme"], "dark", "Sign out must preserve sangam_win_theme");
  // Stay signed in unchecked -> must NOT persist
  await hooks.activateDesktopSession({ access_token: "ephemeral-tok", user: { id: "u2" } }, { persist: false });
  assert.strictEqual(vaultData.session, null, "Unchecked Stay signed in must NOT persist to vault");
  await hooks.signOutDesktop();
  console.log("  PASS [2/8] DPAPI-only session storage, Stay signed in & clean Sign Out verified");

  // [3/8] QR 2-minute expiry, auto-rotation, 6-digit code & polling stops when login hidden
  const q1 = hooks.rotateDesktopQr();
  assert(q1.uri.includes("&e="), "QR URI must include expiry");
  assert(Buffer.byteLength(q1.uri, "utf8") <= 78, `QR URI exceeds QRv4 78-byte limit (${Buffer.byteLength(q1.uri, "utf8")} bytes): ${q1.uri}`);
  const expParam = new URLSearchParams(q1.uri.split("?")[1]).get("e");
  const parsedExpSec = parseInt(expParam, 36);
  const nowSec = Math.floor(Date.now() / 1000);
  assert(parsedExpSec > nowSec + 60 && parsedExpSec <= nowSec + 130, `Decoded base36 expiry out of 2-min window: ${parsedExpSec}`);
  const c1 = await hooks.computePairingCode6(q1.code, q1.key);
  assert(/^\d{3} \d{3}$/.test(c1), `Invalid 6-digit pairing code: ${c1}`);
  // Force expiry and poll -> must rotate to a new code and NOT fetch expired blob
  hooks.setQrExpiresAt(Date.now() - 1000);
  resetFetchCalls();
  await hooks.pollDesktopQrPairing();
  assert.notStrictEqual(hooks.state.desktopCode, q1.code, "Expired QR MUST auto-rotate!");
  assert.strictEqual(getFetchCalls(), 0, "Expired QR must not poll old blob");
  // Hide login screen -> polling must stop
  els["screenAuth"].classList.add("hidden");
  resetFetchCalls();
  await hooks.pollDesktopQrPairing();
  assert.strictEqual(getFetchCalls(), 0, "Polling must stop when login screen is hidden");
  els["screenAuth"].classList.remove("hidden");
  if (isRepoRoot) {
    const chatsKt = fs.readFileSync(path.join(root, "app/src/main/java/com/arangam/messenger/ui/ChatsScreen.kt"), "utf8");
    assert(chatsKt.includes("Link a new device?") && chatsKt.includes("parsedDesktop.isExpired()"), "Android confirmation dialog / expiry refusal missing");
  }
  console.log("  PASS [3/8] QR 2-min expiry, auto-rotation, 6-digit code, polling guard & Android dialog verified");

  // [4/8] Call-signal forgery: unknown attacker key MUST be rejected!
  const alice = makeSandbox().sandbox.SangamCrypto;
  const bob = makeSandbox().sandbox.SangamCrypto;
  const attacker = makeSandbox().sandbox.SangamCrypto;
  const aliceId = await alice.ensureLocalSignalIdentity();
  const bobId = await bob.ensureLocalSignalIdentity();
  await attacker.ensureLocalSignalIdentity();
  const callId = "call-forgery-test-1";
  const legitOffer = await alice.encryptCallSignal(callId, "offer", bobId.identity.pub, JSON.stringify({ sdp: "v=0\r\na=fingerprint:sha-256 LEG" }));
  const forgedOffer = await attacker.encryptCallSignal(callId, "offer", bobId.identity.pub, JSON.stringify({ sdp: "v=0\r\na=fingerprint:sha-256 EVIL" }));
  const okDec = await bob.decryptCallSignal(callId, "offer", legitOffer, aliceId.identity.pub);
  assert(okDec && okDec.plain.includes("LEG"), "Legitimate signal from trusted Alice must decrypt");
  const evilDec = await bob.decryptCallSignal(callId, "offer", forgedOffer, aliceId.identity.pub);
  assert.strictEqual(evilDec, null, "FORGERY BUG: Signal from unknown attacker key MUST be rejected!");
  assert(!appSrc.includes("if (dec.senderPub) callPeerIdentityPub = dec.senderPub"), "Windows must never overwrite callPeerIdentityPub from payload");
  if (isRepoRoot) {
    const cryptoKt = fs.readFileSync(path.join(root, "app/src/main/java/com/arangam/messenger/core/Crypto.kt"), "utf8");
    const sangamKt = fs.readFileSync(path.join(root, "app/src/main/java/com/arangam/messenger/data/Sangam.kt"), "utf8");
    assert(cryptoKt.includes("expectedPeerIdentityPubB64: String") && cryptoKt.includes("MessageDigest.isEqual"), "Android Crypto.decryptCallSignal must verify trusted peer key");
    assert(!sangamKt.includes("callPeerPubCache[callId] = senderPub"), "Android Sangam.kt must never overwrite callPeerPubCache from payload");
  }
  console.log("  PASS [4/8] Call-signal forgery with unknown attacker key rejected (Windows + Android verified)");

  // [5/8] Encrypted document (t="d") round-trip & tamper rejection
  const SC = sandbox.SangamCrypto;
  const secretPdf = Buffer.from("%PDF-1.7 CONFIDENTIAL CONTRACT #99812");
  const enc = await SC.mediaEncrypt(new Uint8Array(secretPdf));
  assert(!Buffer.from(enc.encrypted).includes(Buffer.from("CONFIDENTIAL")), "Ciphertext leaked plaintext!");
  const dec = await SC.mediaDecrypt(enc.encrypted, enc.keyB64, enc.ivB64);
  assert.strictEqual(Buffer.from(dec).toString("utf8"), secretPdf.toString("utf8"));
  const bad = new Uint8Array(enc.encrypted);
  bad[bad.length - 1] ^= 0xff;
  let threw = false;
  try { await SC.mediaDecrypt(bad, enc.keyB64, enc.ivB64); } catch (e) { threw = true; }
  assert(threw, "Tampered encrypted document must fail GCM authentication");
  console.log("  PASS [5/8] Encrypted document (t=\"d\") AES-256-GCM round-trip & tamper rejection");

  // [6/8] Incoming call desktop Notification respects blockedUsers & mutedChats
  hooks.state.blockedUsers["blocked-caller"] = true;
  hooks.state.mutedChats["muted-caller"] = true;
  assert.strictEqual(hooks.maybeNotifyIncomingCall({ caller: "blocked-caller" }, "Blocked", false), false);
  assert.strictEqual(hooks.maybeNotifyIncomingCall({ caller: "muted-caller" }, "Muted", true), false);
  assert.strictEqual(notifications.length, 0);
  assert.strictEqual(hooks.maybeNotifyIncomingCall({ caller: "friend-1" }, "Alice", true), true);
  assert.strictEqual(notifications.length, 1);
  console.log("  PASS [6/8] Incoming call desktop Notification enforces blockedUsers & mutedChats");

  // [7/8] Store packaging, uninstall cleanup & ENCRYPTION_VERIFIED = false
  assert(builderSrc.includes("deleteAppDataOnUninstall: true"), "NSIS deleteAppDataOnUninstall must be true");
  assert(!fs.existsSync(path.join(winRoot, "build_msix.ps1")), "build_msix.ps1 must be deleted");
  assert(!fs.existsSync(path.join(winRoot, "AppxManifest.xml.template")), "AppxManifest.xml.template must be deleted");
  assert(/ENCRYPTION_VERIFIED\s*:\s*false/.test(cfgSrc), "ENCRYPTION_VERIFIED must remain false");
  if (isRepoRoot) {
    const gradleSrc = fs.readFileSync(path.join(root, "app/build.gradle.kts"), "utf8");
    assert(gradleSrc.includes('buildConfigField("boolean", "ENCRYPTION_VERIFIED", "false")'));
  }
  console.log("  PASS [7/8] Store packaging, uninstall cleanup & ENCRYPTION_VERIFIED=false verified");

  // [8/8] Pre-link old chat label
  assert(appSrc.includes("Sent before this device was linked"), "Windows missing pre-link message label");
  if (isRepoRoot) {
    const chatKt = fs.readFileSync(path.join(root, "app/src/main/java/com/arangam/messenger/ui/ChatScreen.kt"), "utf8");
    assert(chatKt.includes("Sent before this device was linked"), "Android missing pre-link message label");
  }
  console.log("  PASS [8/8] Pre-link message label ('Sent before this device was linked') verified");

  console.log("V2.15.2 PACK SUMMARY: 8/8 PASSED");
})().catch((e) => { console.error(e); process.exit(1); });
