module.exports = {
  content: ['./cmkey.html'],
  darkMode: 'class',
  theme: {
    extend: {
      fontFamily: {
        sans: ['"Segoe UI Variable Text"', '"Segoe UI Variable"', '"Segoe UI"', 'system-ui', 'sans-serif'],
        mono: ['"Cascadia Code"', 'Consolas', 'ui-monospace', 'monospace'],
      },
      boxShadow: {
        'win-window': '0 26px 68px -14px rgba(15, 23, 42, 0.24), 0 6px 20px -4px rgba(15, 23, 42, 0.12), 0 0 0 1px rgba(15, 23, 42, 0.09), inset 0 1px 0 rgba(255, 255, 255, 0.74)',
        'win-window-dark': '0 32px 76px -14px rgba(0, 0, 0, 0.75), 0 8px 24px -4px rgba(0, 0, 0, 0.5), 0 0 0 1px rgba(255, 255, 255, 0.12), inset 0 1px 0 rgba(255, 255, 255, 0.06)',
        'win-flyout': '0 18px 42px -10px rgba(15, 23, 42, 0.24), 0 0 0 1px rgba(15, 23, 42, 0.09)',
        'win-flyout-dark': '0 22px 48px -10px rgba(0, 0, 0, 0.72), 0 0 0 1px rgba(255, 255, 255, 0.14)',
      },
    },
  },
  plugins: [],
};
