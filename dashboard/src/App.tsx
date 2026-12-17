import { useEffect, useState } from 'react';
import { createClient, type ApiClient } from './api/client';
import { BreakersView } from './components/BreakersView';
import { ErrorBoundary } from './components/ErrorBoundary';
import { GuardView } from './components/GuardView';
import { ModelsView } from './components/ModelsView';
import { Overview } from './components/Overview';

const SCREENS = [
  ['Visão geral', Overview],
  ['Latência por modelo', ModelsView],
  ['Circuit breakers', BreakersView],
  ['Guard', GuardView],
] as const;

const POLL_OPTIONS = [
  [0, 'Desligada'],
  [5000, '5 s'],
  [15000, '15 s'],
  [30000, '30 s'],
  [60000, '60 s'],
] as const;

type Theme = 'light' | 'dark';

function initialTheme(): Theme {
  const saved = localStorage.getItem('theme');
  if (saved === 'light' || saved === 'dark') return saved;
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
}

const defaultClient = createClient();

export function App({ client = defaultClient, defaultPollMs = 15000 }: { client?: ApiClient; defaultPollMs?: number }) {
  const [screen, setScreen] = useState(0);
  const [pollMs, setPollMs] = useState(defaultPollMs);
  const [theme, setTheme] = useState<Theme>(initialTheme);
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
  }, [theme]);
  const Current = SCREENS[screen]![1];
  const next: Theme = theme === 'dark' ? 'light' : 'dark';

  return (
    <>
      <a className="skip" href="#conteudo">
        Pular para o conteúdo
      </a>
      <header className="topbar">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true" />
          <div>
            <h1>LLM Router</h1>
            <p>Observabilidade e guard</p>
          </div>
        </div>
        <div className="controls">
          <label className="poll">
            <span>Atualização automática</span>
            <select value={pollMs} onChange={(e) => setPollMs(Number(e.target.value))}>
              {POLL_OPTIONS.map(([v, label]) => (
                <option key={v} value={v}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          <button
            type="button"
            className="ghost"
            aria-label={next === 'dark' ? 'Ativar tema escuro' : 'Ativar tema claro'}
            onClick={() => {
              localStorage.setItem('theme', next);
              setTheme(next);
            }}
          >
            {next === 'dark' ? 'Escuro' : 'Claro'}
          </button>
        </div>
        <nav aria-label="Telas">
          {SCREENS.map(([name], i) => (
            <button key={name} type="button" aria-current={i === screen ? 'page' : undefined} onClick={() => setScreen(i)}>
              {name}
            </button>
          ))}
        </nav>
      </header>
      <main id="conteudo" tabIndex={-1}>
        <ErrorBoundary key={screen}>
          <Current client={client} pollMs={pollMs} />
        </ErrorBoundary>
      </main>
    </>
  );
}
