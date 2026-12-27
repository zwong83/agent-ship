import { useEffect, useState, type FormEvent } from 'react';
import { createPortal } from 'react-dom';
import { ApiError, errorText, request, type Session } from './api';
import { Button, Field, formData } from './ui';
import { Brand } from './brand';
import { MissionScene } from './mission-scene';
import { PasswordField } from './password-field';

type Device = { id: string; label: string; lastUsed: string };

function deviceName(label: string) {
  const browser = ['Edg', 'Firefox', 'Chrome', 'Safari'].find(name => label.includes(name));
  const os = ['Android', 'iPhone', 'iPad', 'Windows', 'Mac', 'Linux'].find(name => label.includes(name));
  return [browser === 'Edg' ? 'Edge' : browser ?? 'Browser', os].filter(Boolean).join(' · ');
}

const graphemes = new Intl.Segmenter(undefined, { granularity: 'grapheme' });

function LocalInboxLink() {
  const [enabled, setEnabled] = useState(false);
  useEffect(() => {
    if (!['127.0.0.1', 'localhost', '[::1]'].includes(window.location.hostname)) return;
    const controller = new AbortController();
    request<{ localInbox: boolean }>('/auth/info', { signal: controller.signal })
      .then(info => setEnabled(info.localInbox))
      .catch(() => { /* Signup still works without the local shortcut. */ });
    return () => controller.abort();
  }, []);
  return enabled ? <a className="local-inbox" href="http://127.0.0.1:4414/" target="_blank" rel="noopener noreferrer">
    Open local inbox<span className="sr-only"> (opens in a new tab)</span>
    <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true">
      <path d="M8 4H4v12h12v-4M11 3h6v6M17 3l-9 9" />
    </svg>
  </a> : null;
}

type AuthMessage = { text: string; tone: 'error' | 'success' };
function AuthMessageToast({ message }: { message: AuthMessage }) {
  const [visible, setVisible] = useState(true);
  useEffect(() => {
    const timer = window.setTimeout(() => setVisible(false), 5000);
    return () => window.clearTimeout(timer);
  }, []);

  if (!visible) return null;
  return <div className="auth-message-stack">
    <div className={'auth-message ' + message.tone}>
      <span className="auth-message-icon" aria-hidden="true">{message.tone === 'error' ? '!' : '✓'}</span>
      <p className="auth-message-text">{message.text}</p>
      <button type="button" className="auth-message-close" aria-label="Dismiss notification" onClick={() => setVisible(false)}>
        <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" aria-hidden="true">
          <path d="m5 5 10 10M15 5 5 15" />
        </svg>
      </button>
    </div>
  </div>;
}

function AuthMessages({ messages }: { messages: AuthMessage[] }) {
  return createPortal(<div className="auth-messages" role="status" aria-live="polite" aria-atomic="true">
    {messages.map(message => <AuthMessageToast key={message.tone + ':' + message.text} message={message} />)}
  </div>, document.body);
}

function passwordChecks(password: string) {
  return [
    { label: 'At least 8 characters', met: [...password].length >= 8 },
    { label: 'At least one lowercase letter', met: /\p{Ll}/u.test(password) },
    { label: 'At least one uppercase letter', met: /\p{Lu}/u.test(password) },
    { label: 'At least one number', met: /\p{Nd}/u.test(password) },
    { label: 'At least one symbol (such as !, @ or #)', met: /[\p{P}\p{S}]/u.test(password) },
  ];
}

type Props = {
  initialNotice: string;
  route: 'login' | 'register' | 'reset' | 'restore';
  navigate: (path: string) => void;
  onLogin: (session: Session) => void;
};

export function Auth({ route, navigate, onLogin, initialNotice }: Props) {
  const [notice, setNotice] = useState(initialNotice);
  useEffect(() => { window.scrollTo(0, 0); }, [route]);
  return (
    <main className="auth futuristic-shell" data-motion="enabled">
      <div className="ambient-field" aria-hidden="true"><i /><i /><span /></div>
      <section className="auth-intro" aria-labelledby="brand-title">
        <Brand />
        <MissionScene />
        <div className="auth-story">
          <p className="eyebrow auth-kicker"><span /> MULTI-AGENT COMMAND CENTER</p>
          <h1 id="brand-title">Intelligence in motion.<br /><span>Execution in sync.</span></h1>
          <p>Specialized agents. Connected workflows.<br />Command every stage, from requirements to delivery.</p>
        </div>
        <p className="auth-caption"><span className="signal-dot" /> LOCAL EXECUTION <span className="caption-divider">/</span> CONNECTED INTELLIGENCE</p>
      </section>
      <div className="auth-form" data-route={route}>
        <Credentials key={route} route={route} notice={notice} onLogin={onLogin}
          navigate={(path, message = '') => { setNotice(message); navigate(path); }} />
      </div>
    </main>
  );
}

function Credentials({ route, notice, onLogin, navigate }: {
  route: Props['route'];
  notice: string;
  onLogin: Props['onLogin'];
  navigate: (path: string, message?: string) => void;
}) {
  const registration = route === 'register';
  const restoring = route === 'restore';
  const needsCode = route !== 'login';
  const newPassword = registration || route === 'reset';
  const action = { login: 'Sign in', register: 'Create account', reset: 'Reset password', restore: 'Restore account' }[route];
  const hint = {
    login: '',
    register: 'Use the email address on your invitation.',
    reset: 'Request a code to choose a new password. Resetting signs you out on all devices.',
    restore: 'Restore a deactivated account within 30 days. Your password will stay the same.',
  }[route];
  const [devices, setDevices] = useState<Device[]>([]);
  const [sending, setSending] = useState(false);
  const [sent, setSent] = useState(false);
  const [adult, setAdult] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  const [passwordValue, setPasswordValue] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [details, setDetails] = useState({ name: '', username: '', email: '', code: '' });
  const [touched, setTouched] = useState<Partial<Record<keyof typeof details, boolean>>>({});
  const checks = passwordChecks(passwordValue);
  const passwordReady = checks.every(check => check.met) && [...passwordValue].length <= 128 && !passwordValue.includes('\0');
  const passwordsMatch = newPassword && passwordReady && confirmation.length > 0
    ? passwordValue === confirmation : undefined;
  const fieldErrors = {
    name: registration && (!details.name.trim() || [...graphemes.segment(details.name.trim())].length > 50)
      ? 'Enter a display name of up to 50 characters.' : '',
    username: registration && !/^[a-zA-Z0-9_.]{3,30}$/.test(details.username)
      ? 'Use 3–30 letters, digits, underscores or periods.' : '',
    email: !/^[^@\s,;<>]+@[^@\s,;<>]+\.[^@\s,;<>]+$/.test(details.email.trim()) ? 'Enter a valid email.' : '',
    code: !/^[A-Za-z0-9_-]{12}$/.test(details.code.trim()) ? 'Enter the 12-character code from your email.' : '',
  };
  const ready = (!newPassword || passwordsMatch === true) && (!registration || adult) && !Object.values(fieldErrors).some(Boolean);
  const messages: AuthMessage[] = [];
  if (error) messages.push({ text: error, tone: 'error' });
  if (passwordsMatch === false) messages.push({ text: 'Passwords do not match.', tone: 'error' });
  if (needsCode) for (const key of Object.keys(fieldErrors) as (keyof typeof details)[]) {
    if (touched[key] && fieldErrors[key]) messages.push({ text: fieldErrors[key], tone: 'error' });
  }
  if (!messages.length) {
    if (sent && !details.code) messages.push({ text: 'Check your inbox. Eligible addresses receive a code valid for 15 minutes.', tone: 'success' });
    else if (!needsCode && notice) messages.push({ text: notice, tone: 'success' });
    else if (passwordsMatch) messages.push({ text: 'Passwords match.', tone: 'success' });
  }

  function updateDetail(key: keyof typeof details, value: string) {
    if (key === 'email') {
      setSent(false);
      setTouched(previous => ({ ...previous, code: false }));
    }
    setDetails(current => key === 'email' ? { ...current, email: value, code: '' } : { ...current, [key]: value });
    setError('');
  }

  function touch(key: keyof typeof details) { setTouched(current => ({ ...current, [key]: true })); }

  async function sendCode() {
    if (fieldErrors.email || sending || pending) return;
    setError('');
    setSent(false);
    setSending(true);
    try {
      await request('/auth/code', { method: 'POST', body: {
        email: details.email.trim(), purpose: registration ? 'Register' : restoring ? 'Restore' : 'Reset',
      } });
      updateDetail('code', '');
      setTouched(previous => ({ ...previous, code: false }));
      setSent(true);
    } catch (err) {
      setError(errorText(err));
    } finally {
      setSending(false);
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    const { text } = formData(event);
    if (pending || sending || (needsCode && !ready)) return;
    if (!needsCode && (!text('identifier').trim() || !text('password'))) {
      setError('Enter your username or email and password.');
      return;
    }
    setError('');
    setPending(true);
    try {
      const proof = { email: details.email.trim(), code: details.code.trim() };
      if (restoring) {
        await request('/auth/restore', { method: 'POST', body: proof });
        navigate('/login', 'Account restored. Sign in with your existing password.');
      } else if (newPassword) {
        const body = { ...proof, password: passwordValue, confirmPassword: confirmation };
        if (registration) {
          await request('/register', { method: 'POST', body: {
            ...body, name: details.name.trim(), username: details.username, adult: adult ? 'yes' : '',
          } });
          navigate('/login', 'Account verified. Sign in to open your workspace.');
        } else {
          await request('/auth/reset', { method: 'POST', body });
          navigate('/login', 'Password updated. Sign in again.');
        }
      } else {
        const replace = text('replace') || undefined;
        if (devices.length && !replace) {
          setError('Select a device to sign out.');
          return;
        }
        const result = await request<Session | { devices: Device[] }>('/login', {
          method: 'POST', body: { identifier: text('identifier').trim(), password: text('password'), replace },
        });
        if ('devices' in result) setDevices(result.devices);
        else onLogin(result);
      }
    } catch (err) {
      setDevices([]);
      setError(err instanceof ApiError && err.status === 401
        ? 'Check your username or email and password.' : errorText(err));
    } finally {
      setPending(false);
    }
  }

  return <>
    {!registration && <p className="eyebrow">Workspace account</p>}
    <h2>{needsCode ? action : 'Sign in to AgentShip'}</h2>
    {hint && <p className="auth-hint">{hint}</p>}
    <AuthMessages messages={messages} />
    <form className="grid form-stack" noValidate onSubmit={submit}>
      {needsCode ? <>
        <Field label="Email"><input name="email" required type="email" maxLength={254} autoComplete="email"
          placeholder={registration ? undefined : 'Your verified email'}
          value={details.email} readOnly={sending} aria-invalid={!!(touched.email && fieldErrors.email)}
          onBlur={() => touch('email')} onChange={event => updateDetail('email', event.target.value)} /></Field>
        <div className="email-proof">
          <Button variant="ghost send-code" disabled={pending || sending || !!fieldErrors.email} onClick={sendCode}>
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden="true">
              <rect x="2" y="5" width="20" height="14" rx="2" /><path d="m3 6 9 7 9-7" />
            </svg>
            {sending ? 'Sending…' : sent ? 'Resend code' : 'Send verification code'}
          </Button>
          <div className="code-field">
            <div className="code-heading">
              <label htmlFor="verification-code">Verification code</label>
              <LocalInboxLink />
            </div>
            <input id="verification-code" name="code" required autoComplete="one-time-code" placeholder="12 characters" spellCheck={false}
              autoCapitalize="none" value={details.code} readOnly={sending} aria-invalid={!!(touched.code && fieldErrors.code)}
              onBlur={() => touch('code')} onChange={event => updateDetail('code', event.target.value)} />
          </div>
        </div>
        {registration && <>
          <Field label="Display name"><input name="name" required autoComplete="name" value={details.name}
            aria-invalid={!!(touched.name && fieldErrors.name)} onBlur={() => touch('name')} onChange={event => updateDetail('name', event.target.value)} /></Field>
          <div className="username-field">
            <Field label="Username"><input name="username" required maxLength={30} autoComplete="username" value={details.username} aria-describedby="username-help"
              aria-invalid={!!(touched.username && fieldErrors.username)} onBlur={() => touch('username')} onChange={event => updateDetail('username', event.target.value)} /></Field>
            <small id="username-help">3–30 letters, numbers, underscores or periods.</small>
          </div>
          <label className="age-check"><input name="adult" type="checkbox" required checked={adult}
            onChange={event => setAdult(event.target.checked)} />I am at least 18 years old</label>
        </>}
      </> : <Field label="Username or email"><input name="identifier" required autoComplete="username"
        onChange={() => { setError(''); setDevices([]); }} /></Field>}
      {!restoring && <PasswordField label="Password" name="password" required autoComplete={newPassword ? 'new-password' : 'current-password'}
          aria-describedby={newPassword ? 'password-requirements password-limit' : undefined}
          value={passwordValue} onChange={event => {
            setPasswordValue(event.target.value);
            setDevices([]);
            setError('');
            if (!event.target.value) setConfirmation('');
          }} />}
      {newPassword && <div className="password-guidance">
        <ul id="password-requirements" className="password-checklist" aria-label="Password requirements">
          {checks.map(check => <li key={check.label} className={check.met ? 'met' : ''}>
            <span aria-hidden="true">{check.met ? '✓' : '○'}</span>
            <span className="sr-only">{check.met ? 'Met: ' : 'Not met: '}</span>{check.label}
          </li>)}
        </ul>
        <small id="password-limit">Maximum 128 characters. Spaces do not count as symbols.</small>
      </div>}
      {newPassword && <PasswordField label="Confirm password" name="confirmPassword" required autoComplete="new-password" disabled={!passwordReady}
          matches={passwordsMatch} value={confirmation} onChange={event => { setConfirmation(event.target.value); setError(''); }} />}
      {devices.length > 0 ? <fieldset className="device-choices">
        <legend>Five devices are active. Select one to sign out.</legend>
        {devices.map(device => <label key={device.id}>
          <input type="radio" name="replace" value={device.id} required />
          <span>{deviceName(device.label)}<small>{new Date(device.lastUsed).toLocaleString()}</small></span>
        </label>)}
        <Button onClick={() => setDevices([])} disabled={pending}>Cancel</Button>
        <button className="accent" disabled={pending}>Sign out selected device and continue</button>
      </fieldset> : <button className="accent auth-submit" disabled={sending || pending || (needsCode && !ready)}>
        {pending ? 'Submitting…' : action}
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <path d="M4 12h16m-7-7 7 7-7 7" />
        </svg>
      </button>}
      <div className="auth-switch">
        {needsCode ? <>
          {registration && 'Already have an account?'}
          <Button disabled={pending} onClick={() => navigate('/login')}>{registration ? 'Sign in' : 'Back to sign in'}</Button>
        </> : <>
          <Button disabled={pending} onClick={() => navigate('/register')}>Join with invite</Button>
          <Button disabled={pending} onClick={() => navigate('/reset')}>Forgot password?</Button>
          <Button disabled={pending} onClick={() => navigate('/restore')}>Restore account</Button>
        </>}
      </div>
    </form>
  </>;
}

export function DeactivateAccount({ csrf, confirmLeave, onSessionEnd }: {
  csrf: string;
  confirmLeave: () => boolean;
  onSessionEnd: (notice?: string) => void;
}) {
  const [expanded, setExpanded] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');

  async function submit(event: FormEvent<HTMLFormElement>) {
    const { text } = formData(event);
    if (pending || !confirmLeave()) return;
    setError('');
    setPending(true);
    try {
      const result = await request<{ restoreUntil: string }>('/account/deactivate', {
        method: 'POST', csrf, body: { current: text('current') },
      });
      onSessionEnd('Account deactivated. Restore it before ' + new Date(result.restoreUntil).toLocaleString() + '.');
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) onSessionEnd();
      else setError(errorText(err));
    } finally {
      setPending(false);
    }
  }

  if (!expanded) return <Button variant="ghost deactivate-toggle" onClick={() => setExpanded(true)}>Deactivate account</Button>;
  return <form className="grid form-stack deactivate-account" onSubmit={submit}>
    <h3>Deactivate account</h3>
    <p>All browser sessions will end. You have 30 days to restore access using your verified email.</p>
    <PasswordField label="Current password" name="current" autoComplete="current-password"
      required disabled={pending} onChange={() => setError('')} />
    <AuthMessages messages={error ? [{ text: error, tone: 'error' }] : []} />
    <div className="row">
      <Button disabled={pending} onClick={() => { setExpanded(false); setError(''); }}>Cancel</Button>
      <button className="deactivate-confirm" disabled={pending}>{pending ? 'Deactivating…' : 'Deactivate and sign out'}</button>
    </div>
  </form>;
}
