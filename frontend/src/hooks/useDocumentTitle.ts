import { useEffect } from 'react';

/** Sets the browser tab title (also what screen readers announce on navigation). */
export function useDocumentTitle(title: string | null | undefined): void {
  useEffect(() => {
    document.title = title ? `${title} · NoPilot` : 'NoPilot';
  }, [title]);
}
