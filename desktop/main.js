'use strict';
// Home Cinema desktop shell (Electron main process).
const { app, BrowserWindow, Menu, session, shell, ipcMain } = require('electron');
const path = require('path');
const fs = require('fs');

const APP_HTML = path.join(__dirname, '..', 'app', 'index.html');
const DEFAULT_REPO = 'xskhirtladze/JIGRATV';
const BLOCKLIST_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000;
const BLOCKER_TIMEOUT_MS = 8000;

let win = null;
let pendingUpdate = null; // last update notice, re-sent after page reloads
let updateUrl = null;     // release page for the "Download" action

function repoName() {
  try {
    const info = JSON.parse(fs.readFileSync(path.join(__dirname, 'build-info.json'), 'utf8'));
    if (info && typeof info.repo === 'string' && /^[\w.-]+\/[\w.-]+$/.test(info.repo)) return info.repo;
  } catch (_) { /* not a CI build */ }
  return DEFAULT_REPO;
}

/* ---------- single instance ---------- */
if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (!win) return;
    if (win.isMinimized()) win.restore();
    win.focus();
  });
  app.whenReady().then(start);
}

/* ---------- ad blocking ---------- */
async function setupAdBlocking() {
  const { ElectronBlocker } = require('@ghostery/adblocker-electron');
  const cachePath = path.join(app.getPath('userData'), 'adblock-engine.bin');
  try {
    const age = Date.now() - fs.statSync(cachePath).mtimeMs;
    if (age > BLOCKLIST_MAX_AGE_MS) fs.unlinkSync(cachePath); // force a fresh download
  } catch (_) { /* no cache yet */ }

  const load = ElectronBlocker.fromPrebuiltAdsAndTracking(fetch, {
    path: cachePath,
    read: fs.promises.readFile,
    write: fs.promises.writeFile,
  });
  const timeout = new Promise((_, rej) => setTimeout(() => rej(new Error('blocklist timeout')), BLOCKER_TIMEOUT_MS));
  const blocker = await Promise.race([load, timeout]);
  blocker.enableBlockingInSession(session.defaultSession);
}

/* ---------- window ---------- */
function isAppUrl(url) {
  return typeof url === 'string' && url.startsWith('file://');
}

function createWindow() {
  win = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 720,
    minHeight: 480,
    backgroundColor: '#0e0f13',
    title: 'Home Cinema',
    autoHideMenuBar: true,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });

  const wc = win.webContents;

  // No pop-ups, ever (the player's ads open them on every click).
  wc.setWindowOpenHandler(() => ({ action: 'deny' }));

  // Keep the top-level page on our own file. Iframe navigations are allowed,
  // because the player itself loads from other domains.
  wc.on('will-navigate', (e, url) => {
    if (!isAppUrl(url)) e.preventDefault();
  });
  wc.on('will-redirect', (e, url, _inPlace, isMainFrame) => {
    const main = typeof e.isMainFrame === 'boolean' ? e.isMainFrame : isMainFrame;
    if (main && !isAppUrl(url)) e.preventDefault();
  });

  // F11 toggles fullscreen; Esc leaves it.
  wc.on('before-input-event', (e, input) => {
    if (input.type !== 'keyDown') return;
    if (input.key === 'F11') { win.setFullScreen(!win.isFullScreen()); e.preventDefault(); }
    else if (input.key === 'Escape' && win.isFullScreen()) { win.setFullScreen(false); }
  });

  wc.on('did-finish-load', () => {
    if (pendingUpdate) wc.send('hc:update', pendingUpdate);
  });

  win.once('ready-to-show', () => win.show());
  win.on('closed', () => { win = null; });
  win.loadFile(APP_HTML);
}

function notifyUpdate(info) {
  pendingUpdate = info;
  if (win && !win.isDestroyed()) win.webContents.send('hc:update', info);
}

/* ---------- updates ---------- */
function compareVersions(a, b) {
  const pa = String(a).replace(/^v/, '').split('-')[0].split('.').map(n => parseInt(n, 10) || 0);
  const pb = String(b).replace(/^v/, '').split('-')[0].split('.').map(n => parseInt(n, 10) || 0);
  for (let i = 0; i < 3; i++) {
    if ((pa[i] || 0) !== (pb[i] || 0)) return (pa[i] || 0) > (pb[i] || 0) ? 1 : -1;
  }
  return 0;
}

function setupWindowsUpdater() {
  const { autoUpdater } = require('electron-updater');
  autoUpdater.autoDownload = true;
  autoUpdater.autoInstallOnAppQuit = true;
  autoUpdater.on('update-downloaded', (info) => {
    notifyUpdate({
      message: `Home Cinema ${info.version} is ready to install.`,
      action: 'restart',
      actionLabel: 'Restart & update',
    });
  });
  autoUpdater.on('error', (err) => console.warn('[update]', err && err.message));
  autoUpdater.checkForUpdates().catch(err => console.warn('[update]', err && err.message));
}

// Unsigned Mac (and Linux) builds can't self-update: point people to the release page.
async function checkGitHubRelease() {
  const repo = repoName();
  const res = await fetch(`https://api.github.com/repos/${repo}/releases/latest`, {
    headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'HomeCinema-App' },
  });
  if (!res.ok) return;
  const rel = await res.json();
  const latest = rel.tag_name || rel.name;
  if (!latest || compareVersions(latest, app.getVersion()) <= 0) return;
  updateUrl = rel.html_url || `https://github.com/${repo}/releases/latest`;
  notifyUpdate({
    message: `Home Cinema ${String(latest).replace(/^v/, '')} is available.`,
    action: 'download',
    actionLabel: 'Download',
  });
}

function setupUpdates() {
  if (!app.isPackaged) return;
  if (process.platform === 'win32') setupWindowsUpdater();
  else checkGitHubRelease().catch(err => console.warn('[update]', err && err.message));
}

/* ---------- IPC ---------- */
ipcMain.on('hc:info', (e) => {
  e.returnValue = { platform: process.platform === 'darwin' ? 'mac' : process.platform === 'win32' ? 'windows' : 'linux', version: app.getVersion() };
});

ipcMain.on('hc:update-action', (_e, action) => {
  if (action === 'restart') {
    const { autoUpdater } = require('electron-updater');
    setImmediate(() => autoUpdater.quitAndInstall(true, true));
  } else if (action === 'download') {
    const url = updateUrl || `https://github.com/${repoName()}/releases/latest`;
    if (/^https:\/\/github\.com\//.test(url)) shell.openExternal(url);
  }
});

/* ---------- start ---------- */
async function start() {
  if (process.platform === 'darwin') {
    // Mac needs a minimal menu for Cmd+Q, copy/paste and fullscreen.
    Menu.setApplicationMenu(Menu.buildFromTemplate([
      { role: 'appMenu' }, { role: 'editMenu' },
      { label: 'View', submenu: [{ role: 'togglefullscreen' }, { role: 'reload' }] },
      { role: 'windowMenu' },
    ]));
  } else {
    Menu.setApplicationMenu(null);
  }

  try {
    await setupAdBlocking();
  } catch (err) {
    console.warn('[adblock] starting without ad blocking:', err && err.message);
  }

  createWindow();
  setupUpdates();
}

app.on('window-all-closed', () => app.quit());
