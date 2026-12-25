'use strict';
const { contextBridge, ipcRenderer } = require('electron');
// The page can only read/write its own key vault, nothing else from the system.
contextBridge.exposeInMainWorld('sangamVault', {
  read: () => ipcRenderer.invoke('vault:read'),
  write: (data) => ipcRenderer.invoke('vault:write', data),
  readSession: () => ipcRenderer.invoke('session:read'),
  writeSession: (data) => ipcRenderer.invoke('session:write', data),
  clearSession: () => ipcRenderer.invoke('session:clear')
});

// Native desktop notification bridge (inline Reply, Mark as read & click-to-open).
contextBridge.exposeInMainWorld('arangamNotify', {
  show: (opts) => ipcRenderer.invoke('notif:show', opts),
  onOpen: (cb) => ipcRenderer.on('notif:open', (_ev, payload) => cb(payload)),
  onReply: (cb) => ipcRenderer.on('notif:reply', (_ev, payload) => cb(payload)),
  onRead: (cb) => ipcRenderer.on('notif:read', (_ev, payload) => cb(payload))
});
