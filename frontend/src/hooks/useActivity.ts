import { useEffect, useState } from 'react';
import { loadActivity, type ActivityEntry } from '../utils/activity';

/** Live view of the local activity log (updates when any part of the app records an event). */
export function useActivity(repoId?: string): ActivityEntry[] {
  const [entries, setEntries] = useState<ActivityEntry[]>(() => loadActivity(repoId));
  useEffect(() => {
    const refresh = () => setEntries(loadActivity(repoId));
    refresh();
    window.addEventListener('nopilot:activity', refresh);
    return () => window.removeEventListener('nopilot:activity', refresh);
  }, [repoId]);
  return entries;
}
