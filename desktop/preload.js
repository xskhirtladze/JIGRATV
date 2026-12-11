'use strict';
// Exposes window.homeCinema to the shared web app (app/index.html).
const { contextBridge, ipcRenderer } = require('electron');

const info = ipcRenderer.sendSync('hc:info') || {};
let lastUpdate = null;
const listeners = [];

ipcRenderer.on('hc:update', (_e, update) => {
  lastUpdate = update;
  listeners.forEach(cb => { try { cb(update); } catch (_) {} });
});

contextBridge.exposeInMainWorld('homeCinema', {
  platform: info.platform || 'desktop',
  version: info.version || '',
  onUpdate(cb) {
    if (typeof cb !== 'function') return;
    listeners.push(cb);
    if (lastUpdate) cb(lastUpdate);
  },
  updateAction(action) {
    if (action === 'restart' || action === 'download') ipcRenderer.send('hc:update-action', action);
  },
});
