import { useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { Button, ErrorNotice, Field, InfoNotice, Panel } from '../components/ui';
import { useDocumentTitle } from '../hooks/useDocumentTitle';
import { Link, Navigate, useNavigate, useSearchParams } from '../router/Router';

function PasswordField({ label, value, error, hint, autoComplete, onChange }: {
  label: string; value: string; error?: string; hint?: string; autoComplete: string; onChange: (e: { target: { value: string } }) => void;
}) {
  const [visible, setVisible] = useState(false);
  return (
    <div style={{ position: 'relative' }}>
      <Field label={label} type={visible ? 'text' : 'password'} autoComplete={autoComplete} value={value} error={error} hint={hint} onChange={onChange}
        autoCapitalize="none" spellCheck={false} />
      <button type="button" className="btn btn--small btn--ghost" aria-pressed={visible} onClick={() => setVisible(!visible)}
        style={{ position: 'absolute', right: 0, top: -4 }}>{visible ? 'Hide' : 'Show'}</button>
    </div>
  );
}

const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function useAuthForm() {
  const { status, notice, clearNotice } = useAuth();
  const navigate = useNavigate();
  const next = useSearchParams().get('next');
  const target = next && next.startsWith('/') && !next.startsWith('//') ? next : '/repositories';
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async (action: () => Promise<void>) => {
    setBusy(true);
    setError(null);
    clearNotice();
    try {
      await action();
      navigate(target, { replace: true });
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
      setBusy(false);
    }
  };
  return { status, notice, busy, error, submit, target };
}

export function LoginPage() {
  useDocumentTitle('Sign in');
  const { login } = useAuth();
  const form = useAuthForm();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<{ email?: string; password?: string }>({});

  if (form.status === 'authenticated') return <Navigate to={form.target} />;

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    const next = {
      email: EMAIL.test(email.trim()) ? undefined : 'Enter a valid email address',
      password: password ? undefined : 'Enter your password',
    };
    setErrors(next);
    if (next.email || next.password) return;
    void form.submit(() => login(email.trim(), password));
  };

  return (
    <Panel title="Sign in">
      <form onSubmit={onSubmit} noValidate>
        {form.notice && <div style={{ marginBottom: 16 }}><InfoNotice>{form.notice}</InfoNotice></div>}
        {form.error && <div style={{ marginBottom: 16 }}><ErrorNotice title="Sign-in failed" message={form.error} /></div>}
        <Field label="Email" type="email" autoComplete="email" autoFocus value={email} error={errors.email}
          onChange={(e) => { setEmail(e.target.value); setErrors({ ...errors, email: undefined }); }} />
        <PasswordField label="Password" autoComplete="current-password" value={password} error={errors.password}
          onChange={(e) => { setPassword(e.target.value); setErrors({ ...errors, password: undefined }); }} />
        <Button type="submit" variant="primary" busy={form.busy} icon="send">{form.busy ? 'Signing in' : 'Sign in'}</Button>
        <div className="auth__switch">No account yet? <Link to="/register">Create one</Link></div>
      </form>
    </Panel>
  );
}

export function RegisterPage() {
  useDocumentTitle('Create account');
  const { register } = useAuth();
  const form = useAuthForm();
  const [values, setValues] = useState({ username: '', email: '', password: '' });
  const [errors, setErrors] = useState<Record<string, string | undefined>>({});

  if (form.status === 'authenticated') return <Navigate to={form.target} />;

  const set = (key: keyof typeof values) => (e: { target: { value: string } }) => {
    setValues({ ...values, [key]: e.target.value });
    setErrors({ ...errors, [key]: undefined });
  };

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    const name = values.username.trim();
    const next = {
      username: name.length >= 3 && name.length <= 50 ? undefined : 'Username must be 3 to 50 characters',
      email: EMAIL.test(values.email.trim()) ? undefined : 'Enter a valid email address',
      password: values.password.length >= 8 && values.password.length <= 100 ? undefined : 'Password must be 8 to 100 characters',
    };
    setErrors(next);
    if (next.username || next.email || next.password) return;
    void form.submit(() => register(name, values.email.trim(), values.password));
  };

  return (
    <Panel title="Create account">
      <form onSubmit={onSubmit} noValidate>
        {form.error && <div style={{ marginBottom: 16 }}><ErrorNotice title="Registration failed" message={form.error} /></div>}
        <Field label="Username" autoComplete="username" autoFocus value={values.username} error={errors.username} onChange={set('username')} />
        <Field label="Email" type="email" autoComplete="email" value={values.email} error={errors.email} onChange={set('email')} />
        <PasswordField label="Password" autoComplete="new-password" value={values.password} error={errors.password}
          hint="At least 8 characters" onChange={set('password')} />
        <Button type="submit" variant="primary" busy={form.busy} icon="send">{form.busy ? 'Creating account' : 'Create account'}</Button>
        <div className="auth__switch">Already registered? <Link to="/login">Sign in</Link></div>
      </form>
    </Panel>
  );
}
