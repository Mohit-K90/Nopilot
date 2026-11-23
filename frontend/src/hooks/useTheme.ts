import { useSyncExternalStore } from 'react';

export type Theme = 'light' | 'dark';

const KEY = 'nopilot.theme';
const listeners = new Set<() => void>();
const media = window.matchMedia('(prefers-color-scheme: dark)');

function stored(): Theme | null {
  try {
    const value = localStorage.getItem(KEY);
    return value === 'light' || value === 'dark' ? value : null;
  } catch {
    return null;
  }
}

function current(): Theme {
  return stored() ?? (media.matches ? 'dark' : 'light');
}

function apply(theme: Theme): void {
  document.documentElement.setAttribute('data-theme', theme);
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', theme === 'dark' ? '#0e0f0d' : '#2a2c2b');
  listeners.forEach((notify) => notify());
}

export function setTheme(theme: Theme): void {
  try {
    localStorage.setItem(KEY, theme);
  } catch {
    /* private mode: the choice just is not remembered */
  }
  apply(theme);
}

// Fallback if the pre-paint script in index.html did not run: make sure a theme is always applied.
if (!document.documentElement.hasAttribute('data-theme')) {
  document.documentElement.setAttribute('data-theme', current());
}

// Until the user chooses explicitly, follow the operating system setting.
media.addEventListener('change', () => {
  if (!stored()) apply(current());
});

const subscribe = (notify: () => void) => {
  listeners.add(notify);
  return () => {
    listeners.delete(notify);
  };
};

export function useTheme(): [Theme, (theme: Theme) => void] {
  const theme = useSyncExternalStore(subscribe, current);
  return [theme, setTheme];
}
