/**
 * popup.js — CMKey Combat Mode
 *
 * Cross-browser compatible: dùng chrome.storage.local (Firefox cũng expose
 * namespace `chrome` từ MV3, nên không cần polyfill `browser.*`).
 */

'use strict';

const STORAGE_KEY = 'combat_mode_active';

// ── DOM refs ────────────────────────────────────────────────────────────────
const toggle     = document.getElementById('toggle');
const badge      = document.getElementById('status-badge');
const sampleOut  = document.getElementById('sample-out');

// Sample preview text
const SAMPLE_PLAIN  = 'cmkey combat';
const SAMPLE_COMBAT = 'сʍкԑγ сѻʍხɑτ'; // pre-mapped, khớp GhostEngine.kt

// ── Apply visual state ───────────────────────────────────────────────────────
function applyState(isActive) {
  toggle.checked = isActive;

  if (isActive) {
    badge.textContent = '● ONLINE';
    badge.className   = 'on';
    sampleOut.textContent = SAMPLE_COMBAT;
    sampleOut.classList.remove('dim');
  } else {
    badge.textContent = '● OFFLINE';
    badge.className   = 'off';
    sampleOut.textContent = SAMPLE_PLAIN;
    sampleOut.classList.add('dim');
  }
}

// ── Load saved state on popup open ──────────────────────────────────────────
chrome.storage.local.get([STORAGE_KEY], (result) => {
  const isActive = result[STORAGE_KEY] === true;
  applyState(isActive);
});

// ── Toggle handler ───────────────────────────────────────────────────────────
toggle.addEventListener('change', () => {
  const newState = toggle.checked;

  // Lưu trạng thái vào storage
  chrome.storage.local.set({ [STORAGE_KEY]: newState }, () => {
    applyState(newState);

    // Notify content script trên tab hiện tại (nếu tab đang mở)
    chrome.tabs.query({ active: true, currentWindow: true }, (tabs) => {
      if (tabs[0]?.id) {
        chrome.tabs.sendMessage(tabs[0].id, {
          type: 'COMBAT_MODE_CHANGED',
          active: newState
        }).catch(() => {
          // Tab có thể không có content script (e.g. about:blank, chrome:// pages)
          // Bỏ qua lỗi này an toàn
        });
      }
    });
  });
});
