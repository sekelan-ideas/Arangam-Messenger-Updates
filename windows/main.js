'use strict';
// Arangam for Windows - app shell. Hosts the Arangam client UI in a locked-down window.
const { app, BrowserWindow, Menu, Notification, ipcMain, protocol, session, shell, safeStorage, net, nativeImage, desktopCapturer } = require('electron');
const path = require('path');
const fs = require('fs');
const { pathToFileURL } = require('url');

const SCHEME = 'arangam-app';
const ORIGIN = `${SCHEME}://app`;
const APP_DIR = path.join(__dirname, 'app');

protocol.registerSchemesAsPrivileged([
  { scheme: SCHEME, privileges: { standard: true, secure: true, supportFetchAPI: true } }
]);

if (!app.requestSingleInstanceLock()) { app.quit(); }

let win = null;

// ---------- key vault: Windows DPAPI via Electron safeStorage ----------
function vaultPath() { return path.join(app.getPath('userData'), 'signal_vault.bin'); }
function sessionVaultPath() { return path.join(app.getPath('userData'), 'session_vault.bin'); }

// Node reports origin 'null' for custom schemes, so compare scheme + host explicitly.
function isAppUrl(url) {
  try { const u = new URL(url); return u.protocol === `${SCHEME}:` && u.host === 'app'; } catch { return false; }
}
function isTrusted(event) { return isAppUrl(event.senderFrame && event.senderFrame.url); }

ipcMain.handle('vault:read', (event) => {
  if (!isTrusted(event)) throw new Error('untrusted sender');
  if (!safeStorage.isEncryptionAvailable() || !fs.existsSync(vaultPath())) return null;
  try { return JSON.parse(safeStorage.decryptString(fs.readFileSync(vaultPath()))); }
  catch { return null; }
});

ipcMain.handle('vault:write', (event, data) => {
  if (!isTrusted(event)) throw new Error('untrusted sender');
  if (!safeStorage.isEncryptionAvailable()) throw new Error('Windows secure storage unavailable');
  const tmp = vaultPath() + '.tmp';
  fs.mkdirSync(path.dirname(tmp), { recursive: true });
  fs.writeFileSync(tmp, safeStorage.encryptString(JSON.stringify(data)));
  fs.renameSync(tmp, vaultPath());
  return true;
});

ipcMain.handle('session:read', (event) => {
  if (!isTrusted(event)) throw new Error('untrusted sender');
  if (!safeStorage.isEncryptionAvailable() || !fs.existsSync(sessionVaultPath())) return null;
  try { return JSON.parse(safeStorage.decryptString(fs.readFileSync(sessionVaultPath()))); }
  catch { return null; }
});

ipcMain.handle('session:write', (event, data) => {
  if (!isTrusted(event)) throw new Error('untrusted sender');
  if (!safeStorage.isEncryptionAvailable()) throw new Error('Windows secure storage unavailable');
  const tmp = sessionVaultPath() + '.tmp';
  fs.mkdirSync(path.dirname(tmp), { recursive: true });
  fs.writeFileSync(tmp, safeStorage.encryptString(JSON.stringify(data)));
  fs.renameSync(tmp, sessionVaultPath());
  return true;
});

ipcMain.handle('session:clear', (event) => {
  if (!isTrusted(event)) throw new Error('untrusted sender');
  try { if (fs.existsSync(sessionVaultPath())) fs.unlinkSync(sessionVaultPath()); } catch {}
  return true;
});

// ---------- window ----------
function resolveAppIcon() {
  const baseDir = __dirname.includes('app.asar')
    ? __dirname.replace('app.asar', 'app.asar.unpacked')
    : __dirname;
  for (const name of ['icon.ico', 'icon.png']) {
    const p = path.join(baseDir, 'build', name);
    if (fs.existsSync(p)) {
      const img = nativeImage.createFromPath(p);
      if (img && !img.isEmpty()) return img;
    }
  }
  return undefined;
}

function createWindow() {
  const appIcon = resolveAppIcon();
  win = new BrowserWindow({
    width: 1280, height: 820, minWidth: 980, minHeight: 620,
    title: 'Arangam', backgroundColor: '#0E1315', autoHideMenuBar: true, show: false,
    icon: appIcon,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true, sandbox: true, nodeIntegration: false,
      webSecurity: true, devTools: !app.isPackaged, spellcheck: true
    }
  });
  if (appIcon && typeof win.setIcon === 'function') win.setIcon(appIcon);
  win.once('ready-to-show', () => { if (appIcon && typeof win.setIcon === 'function') win.setIcon(appIcon); win.show(); });
  win.loadURL(`${ORIGIN}/index.html`);

  // Never navigate away from the app; open web links in the user's browser.
  win.webContents.on('will-navigate', (e, url) => { if (!isAppUrl(url)) e.preventDefault(); });
  win.webContents.setWindowOpenHandler(({ url }) => {
    try { const p = new URL(url).protocol; if (p === 'https:' || p === 'mailto:') shell.openExternal(url); } catch {}
    return { action: 'deny' };
  });
  win.on('closed', () => { win = null; });
}

app.whenReady().then(() => {
  if (!process.windowsStore) app.setAppUserModelId('com.arangam.messenger.desktop');

  // Serve ./app over a secure custom origin, with a path-traversal guard.
  protocol.handle(SCHEME, (request) => {
    const rel = decodeURIComponent(new URL(request.url).pathname).replace(/^\/+/, '') || 'index.html';
    const file = path.normalize(path.join(APP_DIR, rel));
    if (!file.startsWith(APP_DIR + path.sep)) return new Response('forbidden', { status: 403 });
    return net.fetch(pathToFileURL(file).toString());
  });

  // Only camera/microphone (calls), notifications and clipboard writes, and only for our own origin.
  const allowed = new Set(['media', 'notifications', 'clipboard-sanitized-write']);
  session.defaultSession.setPermissionRequestHandler((wc, permission, cb, details) => {
    cb(allowed.has(permission) && isAppUrl(details.requestingUrl));
  });
  session.defaultSession.setPermissionCheckHandler((wc, permission, origin) => allowed.has(permission) && isAppUrl(origin));
  // Allow screen sharing during active desktop calls strictly from our own app origin.
  if (typeof session.defaultSession.setDisplayMediaRequestHandler === 'function') {
    session.defaultSession.setDisplayMediaRequestHandler(async (request, callback) => {
      try {
        const reqUrl = request && request.frame ? request.frame.url : '';
        if (reqUrl && !isAppUrl(reqUrl)) return callback({});
        const sources = await desktopCapturer.getSources({ types: ['screen', 'window'] });
        if (sources && sources.length > 0) {
          callback({ video: sources[0] });
        } else {
          callback({});
        }
      } catch {
        callback({});
      }
    });
  }

  Menu.setApplicationMenu(Menu.buildFromTemplate([
    { label: 'Edit', submenu: [{ role: 'undo' }, { role: 'redo' }, { type: 'separator' },
      { role: 'cut' }, { role: 'copy' }, { role: 'paste' }, { role: 'selectAll' }] },
    { label: 'View', submenu: [{ role: 'resetZoom' }, { role: 'zoomIn' }, { role: 'zoomOut' },
      { type: 'separator' }, { role: 'togglefullscreen' }] }
  ]));
  createWindow();
});

app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.on('window-all-closed', () => app.quit());
app.on('web-contents-created', (_e, contents) => { contents.on('will-attach-webview', (ev) => ev.preventDefault()); });

// ---------- native rich Windows notifications with inline Reply & Mark as read ----------
ipcMain.handle('notif:show', (event, opts) => {
  try {
    if (!Notification.isSupported()) return false;
    const { chatId, isGroup, title, body, replyPlaceholder } = opts || {};
    const iconPath = path.join(__dirname, 'build', 'icon.png');
    const n = new Notification({
      title: String(title || 'Arangam'),
      body: String(body || 'New message'),
      icon: fs.existsSync(iconPath) ? iconPath : undefined,
      hasReply: !isGroup && Boolean(chatId),
      replyPlaceholder: String(replyPlaceholder || 'Write a reply...'),
      actions: chatId ? [{ type: 'button', text: 'Mark as read' }] : [],
      closeButtonText: 'Dismiss',
      urgency: 'normal'
    });
    n.on('click', () => {
      if (win) {
        if (win.isMinimized()) win.restore();
        win.show();
        win.focus();
        if (chatId) win.webContents.send('notif:open', { chatId, isGroup: Boolean(isGroup) });
      }
    });
    n.on('reply', (_ev, replyText) => {
      const txt = String(replyText || '').trim();
      if (txt && chatId && win) {
        win.webContents.send('notif:reply', { chatId, isGroup: Boolean(isGroup), text: txt });
      }
    });
    n.on('action', (_ev, idx) => {
      if (idx === 0 && chatId && win) {
        win.webContents.send('notif:read', { chatId, isGroup: Boolean(isGroup) });
      }
    });
    n.show();
    return true;
  } catch (_) {
    return false;
  }
});
