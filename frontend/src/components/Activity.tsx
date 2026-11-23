import { Link } from '../router/Router';
import { ACTIVITY_LABEL, type ActivityEntry } from '../utils/activity';
import { timeAgo } from '../utils/format';

/** Recent actions recorded by this browser. Failed operations use the alert colour. */
export function ActivityList({ entries, limit = 8, showRepo = true }: { entries: ActivityEntry[]; limit?: number; showRepo?: boolean }) {
  if (entries.length === 0) {
    return <p className="muted" style={{ margin: 0 }}>Nothing yet. Actions you take in NoPilot (connect, fetch, index, ask, guide) appear here.</p>;
  }
  return (
    <ul className="activity">
      {entries.slice(0, limit).map((e) => {
        const failed = e.type.endsWith('failed');
        return (
          <li key={e.id}>
            <span className={`lamp lamp--${failed ? 'fail' : 'ok'}`} aria-hidden="true" />
            <div>
              <div>
                <strong>{ACTIVITY_LABEL[e.type]}</strong>
                {showRepo && <> · <Link to={`/repositories/${e.repoId}`}>{e.repo}</Link></>}
              </div>
              {e.detail && <div className="activity__detail">{e.detail}</div>}
            </div>
            <time dateTime={e.at} title={new Date(e.at).toLocaleString()}>{timeAgo(e.at)}</time>
          </li>
        );
      })}
    </ul>
  );
}
