import type { ApiClient } from '../api/client';
import { formatInt, formatPercent } from '../format';
import { usePolling } from '../hooks/usePolling';
import { Badge, isOpen } from './Badge';
import { StateView } from './StateView';

export function BreakersView({ client, pollMs }: { client: ApiClient; pollMs: number }) {
  const { state, reload } = usePolling((s) => client.getBreakers(s), pollMs, [client]);
  return (
    <section aria-labelledby="h-breakers">
      <h2 id="h-breakers">Circuit breakers</h2>
      <StateView state={state} onRetry={reload} isEmpty={(d) => d.breakers.length === 0} emptyMessage="Nenhum circuit breaker registrado.">
        {(d) => (
          <>
            <p aria-live="polite" className="summary-line">
              {d.breakers.filter((b) => isOpen(b.state)).length} de {d.breakers.length} breakers abertos
            </p>
            <div className="breakers">
              {d.breakers.map((b) => (
                <article key={b.name} aria-label={`${b.name} – ${b.tier}`} className={`breaker${isOpen(b.state) ? ' breaker-alert' : ''}`}>
                  <header>
                    <h3>{b.name}</h3>
                    <Badge state={b.state} />
                  </header>
                  <p className="muted">{b.tier}</p>
                  {isOpen(b.state) && <p className="breaker-warning">Tráfego desviado para o próximo tier</p>}
                  <dl>
                    <div><dt>Failure rate</dt><dd>{formatPercent(b.failureRate)}</dd></div>
                    <div><dt>Slow call rate</dt><dd>{formatPercent(b.slowCallRate)}</dd></div>
                    <div><dt>Chamadas no buffer</dt><dd>{formatInt(b.bufferedCalls)}</dd></div>
                    <div><dt>Chamadas com falha</dt><dd>{formatInt(b.failedCalls)}</dd></div>
                    <div><dt>Não permitidas</dt><dd>{formatInt(b.notPermittedCalls)}</dd></div>
                  </dl>
                </article>
              ))}
            </div>
          </>
        )}
      </StateView>
    </section>
  );
}
