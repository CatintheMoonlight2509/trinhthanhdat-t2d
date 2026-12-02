/**
 * content.js — CMKey Combat Mode
 *
 * Biến đổi ký tự NGAY khi gõ (beforeinput), không quét lại toàn bộ ô nhập.
 * Đây là cách mirror chính xác GhostEngine.applyGhostFilter() của bản keyboard:
 * mỗi ký tự vừa nhập được ánh xạ một lần → không bao giờ double-convert, kể cả
 * các ánh xạ lookalike ra ASCII (I→l, S→$).
 *
 * Cross-browser: dùng chrome.storage.local (MV3 Firefox expose namespace `chrome`).
 */

'use strict';

// ── Bảng ký tự — mirror GhostEngine.kt (BẢN CHỐT CUỐI) ────────────────────

// combatMap: chữ thường + đ + các số 2/3/4 (ưu tiên hơn digitMap, giống Kotlin)
const COMBAT_MAP = {
  '2': 'ᒿ', // ᒿ
  '3': 'ვ', // Ვ
  '4': 'Ꮞ', // Ꮞ
  'a': 'ɑ', // ɑ
  'e': 'ԑ', // ԑ
  'i': 'ɩ', // ɩ
  'o': 'ѻ', // ѻ
  'u': 'υ', // υ
  'y': 'γ', // γ
  'b': 'ხ', // ხ
  'c': 'с', // ჺ/с
  'd': 'ძ', // Ძ
  'đ': 'ð', // đ → ð
  'f': 'ғ', // ғ
  'g': 'ԍ', // ԍ
  'h': 'ҥ', // ҥ
  'j': 'ј', // ј
  'k': 'к', // к
  'l': 'ⅼ', // ⅼ
  'm': 'ʍ', // ʍ
  'n': 'ͷ', // ͷ
  'p': 'ρ', // ρ
  'q': 'գ', // գ
  'r': 'я', // я
  's': 'ѕ', // ѕ
  't': 'τ', // τ
  'v': 'ѵ', // ѵ
  'w': 'ω', // ω
  'x': 'ӿ', // ӿ
  'z': 'ƶ', // ƶ
};

// uppercaseMap: chữ HOA có ký tự riêng (Shift + Letter), + Đ, Ư
const UPPER_MAP = {
  'A': '₳', // ₳
  'B': 'β', // β
  'C': 'Ҫ', // Ҫ
  'D': 'Ԁ', // Ԁ
  'Đ': 'Ð', // Đ → Ð
  'E': '€', // €
  'F': 'Ғ', // Ғ
  'G': '₲', // ₲
  'H': 'Ң', // Ң
  'I': 'l',       // l (lookalike có chủ đích)
  'J': 'Ј', // Ј
  'K': '₭', // ₭
  'L': 'Լ', // Լ
  'M': 'Ϻ', // Ϻ
  'N': 'Ͷ', // Ͷ
  'O': 'Ѻ', // Ѻ
  'P': 'Ҏ', // Ҏ
  'Q': 'Չ', // Չ
  'R': 'Я', // Я
  'S': '$',       // $ (lookalike có chủ đích)
  'T': 'Ҭ', // Ҭ
  'U': 'Ա', // Ա
  'Ư': 'Մ', // Ư → Մ
  'W': 'Ԝ', // Ԝ
  'X': 'χ', // χ
  'Y': 'ϒ', // ϒ
  'Z': 'Ζ', // Ζ
};

// digitMap: số (2/3/4 bị combatMap che, giữ đủ để mirror thứ tự tra cứu)
const DIGIT_MAP = {
  '0': 'θ', // θ
  '1': 'ӏ', // ӏ
  '2': '２', // ２
  '3': 'ვ', // Ვ
  '4': 'Ꮞ', // Ꮞ
  '5': 'Ƽ', // Ƽ
  '6': 'б', // б
  '7': '⁊', // ⁊
  '8': 'Ȣ', // Ȣ
  '9': '୨', // ୨
};

/**
 * Ánh xạ MỘT ký tự — mirror chính xác GhostEngine.applyGhostFilter() cho 1 char.
 * Thứ tự tra: uppercaseMap (nếu là chữ hoa) → combatMap(lower) → digitMap(lower).
 * Không tìm thấy → giữ nguyên.
 * @param {string} ch một ký tự (code point)
 * @returns {string}
 */
function transformChar(ch) {
  const isUpper = ch !== ch.toLowerCase() && ch === ch.toUpperCase();
  const lower = ch.toLowerCase();

  // 1. Chữ hoa có ký tự riêng
  if (isUpper && UPPER_MAP[ch] !== undefined) return UPPER_MAP[ch];

  // 2. combatMap (chữ thường / số 2·3·4 / đ), rồi digitMap
  let rep = COMBAT_MAP[lower];
  if (rep === undefined && /[0-9]/.test(lower)) rep = DIGIT_MAP[lower];

  if (rep !== undefined) {
    return isUpper ? rep.toUpperCase() : rep;
  }
  return ch;
}

// ── State ─────────────────────────────────────────────────────────────────
let combatActive = false;

chrome.storage.local.get(['combat_mode_active'], (result) => {
  combatActive = result.combat_mode_active === true;
});

chrome.runtime.onMessage.addListener((msg) => {
  if (msg?.type === 'COMBAT_MODE_CHANGED') combatActive = msg.active;
});

// ── Chặn ký tự vừa gõ và thay bằng combat char ─────────────────────────────
// beforeinput cho insertText: e.data là chuỗi vừa nhập (thường 1 char, có thể
// nhiều khi dán/autocomplete). Ta preventDefault rồi tự chèn bản đã transform.
function handleBeforeInput(e) {
  if (!combatActive) return;
  if (e.inputType !== 'insertText' && e.inputType !== 'insertCompositionText') return;
  if (typeof e.data !== 'string' || e.data.length === 0) return;

  // Transform theo từng code point (giữ đúng surrogate pairs)
  let out = '';
  let changed = false;
  for (const cp of e.data) {
    const t = transformChar(cp);
    if (t !== cp) changed = true;
    out += t;
  }
  if (!changed) return;

  const el = e.target;
  if (!el) return;
  if ((el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') && (el.readOnly || el.disabled)) return;

  e.preventDefault();

  // Chèn thủ công tại caret. execCommand giữ được undo stack ở hầu hết trình duyệt.
  if (typeof el.setRangeText === 'function' && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA')) {
    const start = el.selectionStart ?? el.value.length;
    const end = el.selectionEnd ?? start;
    el.setRangeText(out, start, end, 'end');
    el.dispatchEvent(new Event('input', { bubbles: true }));
  } else if (el.isContentEditable || document.designMode === 'on') {
    const ok = document.execCommand('insertText', false, out);
    if (!ok) {
      const sel = window.getSelection();
      if (sel && sel.rangeCount) {
        const range = sel.getRangeAt(0);
        range.deleteContents();
        const node = document.createTextNode(out);
        range.insertNode(node);
        range.setStartAfter(node);
        range.collapse(true);
        sel.removeAllRanges();
        sel.addRange(range);
      }
    }
  }
}

document.addEventListener('beforeinput', handleBeforeInput, true);

// Shadow DOM: gắn listener cho mọi shadowRoot mới tạo
const _origAttachShadow = Element.prototype.attachShadow;
Element.prototype.attachShadow = function (init) {
  const shadow = _origAttachShadow.call(this, init);
  try {
    shadow.addEventListener('beforeinput', handleBeforeInput, true);
  } catch (_) {}
  return shadow;
};

