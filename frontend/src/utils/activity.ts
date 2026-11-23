/**
 * A small local activity log ("what did I do in NoPilot"), kept in this browser only.
 * It records real events the UI performs (nothing is invented) and is wiped on sign-out.
 */
export type ActivityType = 'connected' | 'fetched' | 'fetch_failed' | 'indexed' | 'index_failed' | 'question' | 'guide';

export interface ActivityEntry {
  id: string;
  at: string;
  type: ActivityType;
  repoId: string;
  repo: string;
  detail?: string;
}

const KEY = 'nopilot.activity';
const MAX = 80;

export const ACTIVITY_LABEL: Record<ActivityType, string> = {
  connected: 'Connected',
  fetched: 'Fetched from GitHub',
  fetch_failed: 'GitHub fetch failed',
  indexed: 'AI index built',
  index_failed: 'AI indexing failed',
  question: 'Asked a question',
  guide: 'Generated guide',
};

export function loadActivity(repoId?: string): ActivityEntry[] {
  try {
    const all = JSON.parse(localStorage.getItem(KEY) ?? '[]') as ActivityEntry[];
    return repoId ? all.filter((e) => e.repoId === repoId) : all;
  } catch {
    return [];
  }
}

export function recordActivity(entry: Omit<ActivityEntry, 'id' | 'at'>): void {
  try {
    const next = [{ ...entry, id: crypto.randomUUID(), at: new Date().toISOString() }, ...loadActivity()].slice(0, MAX);
    localStorage.setItem(KEY, JSON.stringify(next));
    window.dispatchEvent(new Event('nopilot:activity'));
  } catch {
    /* storage unavailable: activity is simply not recorded */
  }
}

export const hasActivity = (type: ActivityType): boolean => loadActivity().some((e) => e.type === type);
