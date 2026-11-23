import { memo, useCallback, useEffect, useRef, useState, type KeyboardEvent } from 'react';
import { askQuestion } from '../api/ai';
import { isAbort } from '../api/http';
import type { ChatSource, RetrievalInfo } from '../api/types';
import { Markdown } from '../components/Markdown';
import { Button, CopyButton, ErrorNotice, InfoNotice, Panel, TextArea, useElapsed } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';
import { Link, useSearchParams } from '../router/Router';
import { recordActivity } from '../utils/activity';
import { formatDuration } from '../utils/format';
import { loadChat, loadGuide, saveChat, type ChatMessage } from '../utils/stores';
import { useRepo } from './RepoContext';

const MAX = 1000;
const WARN_AT = 800;
const INPUT_MAX_HEIGHT = 120;
const base = (path: string) => path.split('/').pop() ?? path;

function suggestions(repoName: string, entryPoints: string[], important: string[]): string[] {
  const contextual = [
    ...entryPoints.slice(0, 1).map((p) => `What does ${base(p)} do and how does the application start?`),
    ...important.filter((p) => !entryPoints.includes(p)).slice(0, 2).map((p) => `Explain the role of ${base(p)}.`),
  ];
  return [
    `Explain the architecture of ${repoName}.`,
    'Where does the application start?',
    'Explain the authentication flow.',
    'What are the most important components?',
    'How does data flow through this application?',
    'Which dependencies does this project rely on, and what for?',
    ...contextual,
  ];
}

const INTENT_LABEL: Record<RetrievalInfo['intent'], string> = {
  OVERVIEW: 'overview question',
  ENTRY_POINT: 'entry-point question',
  GENERAL: 'general question',
};

const Sources = memo(function Sources({ repoId, sources, retrieval }: { repoId: string; sources: ChatSource[]; retrieval?: RetrievalInfo }) {
  if (sources.length === 0) {
    return <div className="label" style={{ marginTop: 8 }}>No source references were returned for this answer.</div>;
  }
  const hasCited = sources.some((s) => s.cited);
  return (
    <div className="sources">
      <span className="label">
        Sources{hasCited ? ' · cited in the answer are marked ●' : ''}
        {retrieval ? ` · ${retrieval.chunksUsed} chunks from ${retrieval.filesUsed} files (${INTENT_LABEL[retrieval.intent]})` : ''}
      </span>
      {sources.map((s) => (
        <Link key={`${s.citation}${s.filePath}${s.startLine}`} className={`source${hasCited && !s.cited ? ' source--dim' : ''}`}
          to={`/repositories/${repoId}/files?path=${encodeURIComponent(s.filePath)}&from=${s.startLine}&to=${s.endLine}`}
          title={`Open ${s.filePath} at lines ${s.startLine}-${s.endLine}`}>
          <b>{s.cited ? '● ' : ''}{s.citation}</b><span>{s.filePath}:{s.startLine}-{s.endLine}</span><span title="Relevance">{s.score.toFixed(2)}</span>
        </Link>
      ))}
    </div>
  );
});

/** Memoised so typing in the input box does not re-render (and re-parse) the whole transcript. */
const Message = memo(function Message({ message, repoId }: { message: ChatMessage; repoId: string }) {
  if (message.role === 'user') {
    return <div className="term__q" data-question>{message.text}</div>;
  }
  return (
    <div className="term__a">
      <Markdown text={message.text} />
      <Sources repoId={repoId} sources={message.sources ?? []} retrieval={message.retrieval} />
      <div className="term__tools"><CopyButton text={message.text} label="Copy answer" /></div>
    </div>
  );
});

function exportTranscript(name: string, messages: ChatMessage[]) {
  const body = messages.map((m) => {
    if (m.role === 'user') return `## Q: ${m.text}\n`;
    const sources = (m.sources ?? []).map((s) => `- ${s.citation} \`${s.filePath}:${s.startLine}-${s.endLine}\`${s.cited ? ' (cited)' : ''}`).join('\n');
    return `${m.text}\n\n${sources ? `**Sources**\n${sources}\n` : ''}`;
  }).join('\n');
  const url = URL.createObjectURL(new Blob([`# ${name} — NoPilot Q&A\n\n${body}`], { type: 'text/markdown' }));
  const link = Object.assign(document.createElement('a'), { href: url, download: `${name}-qa.md` });
  link.click();
  URL.revokeObjectURL(url);
}

export function AssistantPage() {
  const { repo, ai, busy, runAi } = useRepo();
  useDocumentTitle(`${repo.owner}/${repo.repoName} · AI Assistant`);
  const prefill = useSearchParams().get('ask');
  const [messages, setMessages] = useState<ChatMessage[]>(() => loadChat(repo.id));
  const [input, setInput] = useState(prefill ?? '');
  const [pending, setPending] = useState<string | null>(null);
  const [error, setError] = useState<{ question: string; previous: string | null; message: string } | null>(null);
  const [cancelled, setCancelled] = useState(false);
  const controller = useRef<AbortController | null>(null);
  const logRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const elapsed = useElapsed(pending !== null);
  const ready = ai?.status === 'READY';
  const guide = loadGuide(repo.id);

  useEffect(() => { saveChat(repo.id, messages); }, [repo.id, messages]);
  useEffect(() => () => controller.current?.abort(), []);

  // Scrolling: while waiting, show the bottom; once an answer arrives, bring its QUESTION to the top
  // so a long answer is read from the start instead of from its last line.
  useEffect(() => {
    const log = logRef.current;
    if (!log) return;
    const last = messages[messages.length - 1];
    if (!pending && !error && last?.role === 'assistant') {
      const questions = log.querySelectorAll('[data-question]');
      const target = questions[questions.length - 1];
      if (target) {
        log.scrollTo({ top: target.getBoundingClientRect().top - log.getBoundingClientRect().top + log.scrollTop - 12 });
        return;
      }
    }
    log.scrollTo({ top: log.scrollHeight });
  }, [messages, pending, error]);

  // Grow the textarea with its content (up to a limit); put the cursor back after each answer.
  useEffect(() => {
    const el = inputRef.current;
    if (el) {
      el.style.height = 'auto';
      el.style.height = `${Math.min(el.scrollHeight, INPUT_MAX_HEIGHT)}px`;
    }
  }, [input]);
  useEffect(() => { if (!pending && ready) inputRef.current?.focus(); }, [pending, ready]);

  const send = useCallback(async (question: string, previous: string | null) => {
    setError(null);
    setCancelled(false);
    setPending(question);
    const abort = new AbortController();
    controller.current = abort;
    try {
      const answer = await askQuestion(repo.id, question, previous, abort.signal);
      setMessages((m) => [...m, { id: crypto.randomUUID(), role: 'assistant', text: answer.answer, sources: answer.sources, retrieval: answer.retrieval }]);
      recordActivity({ type: 'question', repoId: repo.id, repo: `${repo.owner}/${repo.repoName}`, detail: question.slice(0, 90) });
    } catch (e) {
      if (isAbort(e)) setCancelled(true);
      else setError({ question, previous, message: e instanceof Error ? e.message : String(e) });
    } finally {
      setPending(null);
    }
  }, [repo.id, repo.owner, repo.repoName]);

  const ask = useCallback((raw: string) => {
    const question = raw.trim();
    if (!question || pending) return;
    setInput('');
    // Only the previous QUESTION (not any answer) is sent, to help the backend with short follow-ups.
    const previous = [...messages].reverse().find((m) => m.role === 'user')?.text ?? null;
    setMessages((m) => [...m, { id: crypto.randomUUID(), role: 'user', text: question }]);
    void send(question, previous);
  }, [pending, send, messages]);

  const onKey = (e: KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) { e.preventDefault(); ask(input); }
  };

  const list = suggestions(repo.repoName, guide?.facts.entryPoints ?? [], guide?.facts.importantFiles ?? []);

  return (
    <div className="assistant">
      <div className="term" aria-label="Repository assistant">
        <div className="term__log" ref={logRef} role="log" aria-live="polite" aria-relevant="additions">
          {messages.length === 0 && !pending && (
            <div>
              <div className="label">Codebase investigation · {repo.owner}/{repo.repoName}</div>
              <p style={{ margin: '8px 0 12px' }}>Ask about architecture, specific files, dependencies or execution flow. Answers come only from the indexed code.</p>
              <div className="suggest">
                {list.map((s) => <button key={s} disabled={!ready} onClick={() => ask(s)}>{s}</button>)}
              </div>
              {!ready && <p className="label" style={{ marginTop: 12 }}>Suggestions unlock once the AI index is ready.</p>}
            </div>
          )}
          {messages.map((m) => <Message key={m.id} message={m} repoId={repo.id} />)}
          {pending && (
            <div className="term__a" role="status">
              <span className="label">Retrieving context and waiting for the local model · {formatDuration(elapsed)}</span> <span className="cursor" />
              <div style={{ marginTop: 8 }}><Button small onClick={() => controller.current?.abort()}>Cancel</Button></div>
            </div>
          )}
          {cancelled && !pending && <div className="label">Request cancelled.</div>}
          {error && <ErrorNotice title="Question failed" message={error.message} onRetry={() => void send(error.question, error.previous)} />}
        </div>
        <div className="term__input">
          <TextArea ref={inputRef} rows={1} value={input} maxLength={MAX} disabled={!ready || pending !== null} onKeyDown={onKey}
            onChange={(e) => setInput(e.target.value)} aria-label="Question"
            placeholder={ready ? 'Ask about this repository…  (Enter to send, Shift+Enter for a new line)' : 'Build the AI index to enable questions'} />
          {input.length >= WARN_AT && <span className={`term__count${input.length >= MAX ? ' term__count--warn' : ''}`}>{input.length}/{MAX}</span>}
          <Button variant="primary" icon="send" disabled={!ready || !input.trim()} busy={pending !== null} onClick={() => ask(input)}>Ask</Button>
        </div>
      </div>

      <div className="stack">
        {!ready && (
          <Panel title="AI index required">
            <p>{ai?.status === 'INGESTING' ? 'The AI index is being built…' : ai?.status === 'FAILED' ? `The last indexing attempt failed: ${ai.failure_reason ?? 'unknown reason'}` : 'This repository has not been indexed for the assistant yet.'}</p>
            {repo.status === 'READY'
              ? <Button variant="primary" icon="chip" busy={busy === 'ai' || ai?.status === 'INGESTING'} onClick={runAi}>{ai?.status === 'FAILED' ? 'Retry indexing' : 'Build AI index'}</Button>
              : <Link className="btn" to={`/repositories/${repo.id}`}>Fetch the repository first</Link>}
          </Panel>
        )}
        <Panel title="Session">
          <div className="stack" style={{ gap: 10 }}>
            {ready && <div className="label">{ai!.file_count} files · {ai!.chunk_count} chunks indexed</div>}
            <InfoNotice>Each question is answered from freshly retrieved code. Only your previous <em>question</em> is used to understand short follow-ups; earlier answers are never re-sent. The transcript is kept only in this browser tab.</InfoNotice>
            <p className="muted" style={{ fontSize: 12, margin: 0 }}>NoPilot explains existing code. Requests to write or change code are declined.</p>
            <Button small icon="download" disabled={messages.length === 0} onClick={() => exportTranscript(`${repo.owner}-${repo.repoName}`, messages)}>Export transcript</Button>
            <Button small icon="trash" disabled={messages.length === 0 && !error} onClick={() => { setMessages([]); setError(null); setCancelled(false); }}>Clear transcript</Button>
          </div>
        </Panel>
      </div>
    </div>
  );
}
