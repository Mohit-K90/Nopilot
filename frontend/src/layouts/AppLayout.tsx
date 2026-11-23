import { useEffect, useState, type ReactNode } from 'react';
import { useAuth } from '../auth/AuthContext';
import { Icon } from '../components/Icon';
import { CommandPalette } from '../components/CommandPalette';
import { StatusBar } from '../components/StatusBar';
import { ThemeToggle } from '../components/ThemeToggle';
import { Button } from '../components/ui';
import { Link, NavLink } from '../router/Router';

export function AppLayout({ children }: { children: ReactNode }) {
  const { user, logout } = useAuth();
  const [paletteOpen, setPaletteOpen] = useState(false);
  const mac = /Mac/i.test(navigator.platform);

  // Ctrl/Cmd+K toggles the palette anywhere; "/" opens it when you are not typing in a field.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setPaletteOpen((open) => !open);
        return;
      }
      const target = e.target as HTMLElement | null;
      const typing = !!target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.isContentEditable);
      if (e.key === '/' && !typing && !e.ctrlKey && !e.metaKey && !e.altKey) {
        e.preventDefault();
        setPaletteOpen(true);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);
  return (
    <div className="shell">
      <a className="skip" href="#main">Skip to content</a>
      <header className="topbar">
        <Link to="/repositories" className="brand">
          <span className="brand__name">NoPilot</span>
          <span className="brand__tag">Understand with AI. Engineer without it.</span>
        </Link>
        <span className="spacer" />
        <Button small icon="search" className="cmdk" onClick={() => setPaletteOpen(true)} title="Open command palette" aria-keyshortcuts="Control+K">
          <span className="cmdk__text">Command</span><kbd>{mac ? '⌘K' : 'Ctrl K'}</kbd>
        </Button>
        <ThemeToggle />
        {user && (
          <div className="userchip"><strong>{user.username}</strong>{user.email}</div>
        )}
        <Button small icon="power" onClick={logout} title="Sign out">Sign out</Button>
      </header>
      <div className="body">
        <nav className="rail" aria-label="Main">
          <div className="rail__label label">Workspace</div>
          <NavLink to="/repositories"><Icon name="database" />Repositories</NavLink>
          <NavLink to="/account" end><Icon name="user" />Account</NavLink>
        </nav>
        <main id="main" className="main" tabIndex={-1}>{children}</main>
      </div>
      <StatusBar />
      {paletteOpen && <CommandPalette onClose={() => setPaletteOpen(false)} />}
    </div>
  );
}
