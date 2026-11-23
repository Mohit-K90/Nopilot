import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { listRepositories, getRepositoryFiles } from '../api/repositories';
import type { RepoFileMeta, Repository } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { useTheme } from '../hooks/useTheme';
import { useNavigate, usePath } from '../router/Router';

interface Command {
  id: string;
  group: string;
  label: string;
  hint?: string;
  run: () => void;
}

/** 2 = substring (3 if prefix), 1 = letters appear in order (fuzzy), 0 = no match. */
function score(label: string, query: string): number {
  const l = label.toLowerCase();
  const q = query.toLowerCase();
  if (!q) return 1;
  if (l.startsWith(q)) return 3;
  if (l.includes(q)) return 2;
  let at = 0;
  for (const ch of q) {
    at = l.indexOf(ch, at);
    if (at < 0) return 0;
    at++;
  }
  return 1;
}

const REPO_PATH = /^\/repositories\/([0-9a-f-]{36})/i;

export function CommandPalette({ onClose }: { onClose: () => void }) {
  const navigate = useNavigate();
  const path = usePath();
  const { logout } = useAuth();
  const [theme, setTheme] = useTheme();
  const [query, setQuery] = useState('');
  const [active, setActive] = useState(0);
  const [repos, setRepos] = useState<Repository[]>([]);
  const [files, setFiles] = useState<RepoFileMeta[]>([]);
  const [loadError, setLoadError] = useState(false);
  const input = useRef<HTMLInputElement>(null);
  const repoId = REPO_PATH.exec(path)?.[1] ?? null;

  useEffect(() => {
    input.current?.focus();
    const controller = new AbortController();
    listRepositories(controller.signal).then(setRepos).catch(() => setLoadError(true));
    if (repoId) {
      getRepositoryFiles(repoId, controller.signal).then((r) => setFiles(r.files)).catch(() => setFiles([]));
    }
    return () => controller.abort();
  }, [repoId]);

  const go = (to: string) => () => navigate(to);

  const commands = useMemo<Command[]>(() => {
    const list: Command[] = [
      { id: 'nav-repos', group: 'Go to', label: 'Repositories', hint: 'list', run: go('/repositories') },
      { id: 'nav-account', group: 'Go to', label: 'Account', hint: 'profile', run: go('/account') },
    ];
    if (repoId) {
      const base = `/repositories/${repoId}`;
      list.push(
        { id: 'tab-overview', group: 'This repository', label: 'Overview', run: go(base) },
        { id: 'tab-files', group: 'This repository', label: 'Files', run: go(`${base}/files`) },
        { id: 'tab-assistant', group: 'This repository', label: 'AI Assistant', run: go(`${base}/assistant`) },
        { id: 'tab-guide', group: 'This repository', label: 'Onboarding guide', run: go(`${base}/guide`) },
      );
    }
    repos.forEach((r) => list.push({ id: `repo-${r.id}`, group: 'Repositories', label: `${r.owner}/${r.repoName}`, hint: r.status.toLowerCase(), run: go(`/repositories/${r.id}`) }));
    if (repoId) {
      files.forEach((f) => list.push({ id: `file-${f.path}`, group: 'Files', label: f.path, hint: f.language.toLowerCase(), run: go(`/repositories/${repoId}/files?path=${encodeURIComponent(f.path)}`) }));
    }
    list.push(
      { id: 'theme', group: 'Actions', label: theme === 'dark' ? 'Switch to light (paper) mode' : 'Switch to dark (CRT) mode', run: () => setTheme(theme === 'dark' ? 'light' : 'dark') },
      { id: 'logout', group: 'Actions', label: 'Sign out', run: logout },
    );
    return list;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [repoId, repos, files, theme]);

  const results = useMemo(() => {
    const q = query.trim();
    return commands
      .map((c, i) => ({ c, s: c.group === 'Files' && !q ? 0 : score(c.label, q), i }))
      .filter((r) => r.s > 0)
      .sort((a, b) => b.s - a.s || a.i - b.i)
      .slice(0, 40)
      .map((r) => r.c);
  }, [commands, query]);

  useEffect(() => setActive(0), [query]);
  useEffect(() => {
    document.getElementById(`cmd-${active}`)?.scrollIntoView({ block: 'nearest' });
  }, [active]);

  const choose = (command: Command | undefined) => {
    if (!command) return;
    onClose();
    command.run();
  };

  const onKey = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'ArrowDown') { e.preventDefault(); setActive((a) => Math.min(a + 1, results.length - 1)); }
    else if (e.key === 'ArrowUp') { e.preventDefault(); setActive((a) => Math.max(a - 1, 0)); }
    else if (e.key === 'Enter') { e.preventDefault(); choose(results[active]); }
    else if (e.key === 'Escape') { e.preventDefault(); onClose(); }
    else if (e.key === 'Tab') { e.preventDefault(); } // single focus target: keep focus in the dialog
  };

  let lastGroup = '';
  return (
    <div className="palette-backdrop" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose(); }}>
      <div className="palette" role="dialog" aria-modal="true" aria-label="Command palette">
        <input ref={input} className="palette__input" value={query} onChange={(e) => setQuery(e.target.value)} onKeyDown={onKey}
          placeholder="Type a command, repository or file name…" role="combobox" aria-expanded="true" aria-controls="cmd-list"
          aria-activedescendant={results.length ? `cmd-${active}` : undefined} autoComplete="off" spellCheck={false} />
        <ul className="palette__list" id="cmd-list" role="listbox">
          {results.map((c, i) => {
            const header = c.group !== lastGroup ? <li className="palette__group" role="presentation" key={`g-${c.group}-${i}`}>{c.group}</li> : null;
            lastGroup = c.group;
            return (
              <li key={c.id} style={{ listStyle: 'none' }} role="presentation">
                {header}
                <div id={`cmd-${i}`} role="option" aria-selected={i === active} className="palette__item"
                  onMouseMove={() => setActive(i)} onClick={() => choose(c)}>
                  <span>{c.label}</span>{c.hint && <span className="hint">{c.hint}</span>}
                </div>
              </li>
            );
          })}
          {results.length === 0 && <li className="palette__group" role="presentation">No matches{loadError ? ' (could not load repositories)' : ''}</li>}
        </ul>
        <div className="palette__foot"><span><kbd>↑</kbd> <kbd>↓</kbd> move</span><span><kbd>Enter</kbd> run</span><span><kbd>Esc</kbd> close</span></div>
      </div>
    </div>
  );
}
