import { useEffect, useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import { useTheme } from '../hooks/useTheme';

/** Bottom status line: real session, display mode and a live clock. Only this component re-renders each second. */
function Clock() {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), 1000);
    return () => window.clearInterval(timer);
  }, []);
  return (
    <time className="clock" dateTime={now.toISOString()}>
      {now.toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: 'numeric' })} · {now.toLocaleTimeString(undefined, { hour12: false })}
    </time>
  );
}

export function StatusBar() {
  const { user } = useAuth();
  const [theme] = useTheme();
  return (
    <footer className="statusbar">
      <span>NoPilot</span>
      <span>·</span>
      <span>{user ? `session: ${user.email}` : 'no session'}</span>
      <span>·</span>
      <span>display: {theme === 'dark' ? 'CRT' : 'paper'}</span>
      <span>·</span>
      <span>press <kbd>/</kbd> or <kbd>{/Mac/i.test(navigator.platform) ? '⌘' : 'Ctrl'} K</kbd> for commands</span>
      <Clock />
    </footer>
  );
}
