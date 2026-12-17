import { TIERS } from '../api/types';
import type { ApiClient } from '../api/client';
import { formatInt, formatMs, formatUsd } from '../format';
import { usePolling } from '../hooks/usePolling';
import { Badge } from './Badge';
import { TableWrap } from './TableWrap';
import { StateView } from './StateView';

interface Props {
  client: ApiClient;
  pollMs: number;
}

const percentOf = (value: number, max: number) => (max > 0 ? Math.min(100, Math.round((value / max) * 100)) : 0);

function Meter({ label, value, max }: { label: string; value: number; max: number }) {
  const pct = percentOf(value, max);
  return (
    <div className="meter" role="progressbar" aria-label={label} aria-valuemin={0} aria-valuemax={100} aria-valuenow={pct}>
      <div className={`meter-fill${value > max ? ' over' : ''}`} style={{ width: `${pct}%` }} />
    </div>
  );
}

export function Overview({ client, pollMs }: Props) {
  const { state, reload } = usePolling((s) => client.getSummary(s), pollMs, [client]);
  return (
    <section aria-labelledby="h-overview">
      <h2 id="h-overview">Visão geral</h2>
      <StateView state={state} onRetry={reload} isEmpty={(d) => d.totalRequests === 0} emptyMessage="Nenhuma requisição registrada ainda.">
        {(d) => {
          const costOver = d.dailyCostUsd > d.dailyCostThresholdUsd;
          const slaOver = d.p95LatencyMs > d.p95LatencySlaMs;
          const tiers = TIERS.filter((t) => t in d.requestsByTier || t in d.circuitBreakerStates);
          return (
            <>
              <div className="kpis">
                <article className="kpi">
                  <h3>Requisições</h3>
                  <p className="kpi-value">{formatInt(d.totalRequests)}</p>
                  <p className="kpi-sub">{formatInt(d.fallbackCount)} com fallback</p>
                </article>
                <article className={`kpi${costOver ? ' kpi-alert' : ''}`}>
                  <h3>Custo diário</h3>
                  <p className="kpi-value">{formatUsd(d.dailyCostUsd)}</p>
                  <Meter label="Custo diário versus limite" value={d.dailyCostUsd} max={d.dailyCostThresholdUsd} />
                  <p className="kpi-sub">
                    de {formatUsd(d.dailyCostThresholdUsd)} · <span className="flag">{costOver ? 'Acima do limite' : 'Dentro do limite'}</span>
                  </p>
                </article>
                <article className="kpi">
                  <h3>Economia FinOps</h3>
                  <p className="kpi-value">{formatUsd(d.totalFinopsSavingsUsd)}</p>
                  <p className="kpi-sub">vs. custo total {formatUsd(d.totalEstimatedCostUsd)}</p>
                </article>
                <article className={`kpi${slaOver ? ' kpi-alert' : ''}`}>
                  <h3>Latência p95</h3>
                  <p className="kpi-value">{formatMs(d.p95LatencyMs)}</p>
                  <Meter label="Latência p95 versus SLA" value={d.p95LatencyMs} max={d.p95LatencySlaMs} />
                  <p className="kpi-sub">
                    SLA {formatMs(d.p95LatencySlaMs)} · <span className="flag">{slaOver ? 'Acima do SLA' : 'Dentro do SLA'}</span>
                  </p>
                  <p className="kpi-sub">Considera só a janela de 24h, não o histórico inteiro.</p>
                </article>
                <article className="kpi">
                  <h3>Injections bloqueadas</h3>
                  <p className="kpi-value">{formatInt(d.blockedPromptInjections)}</p>
                  <p className="kpi-sub">prompts barrados pelo guard</p>
                </article>
              </div>
              <TableWrap label="Requisições por tier">
                <table>
                  <caption>Requisições por tier</caption>
                  <thead>
                    <tr>
                      <th scope="col">Tier</th>
                      <th scope="col" className="num">
                        Requisições
                      </th>
                      <th scope="col">Breaker</th>
                    </tr>
                  </thead>
                  <tbody>
                    {tiers.map((t) => (
                      <tr key={t}>
                        <th scope="row" data-label="Tier">{t}</th>
                        <td className="num" data-label="Requisições">{formatInt(d.requestsByTier[t] ?? 0)}</td>
                        <td data-label="Breaker">{d.circuitBreakerStates[t] ? <Badge state={d.circuitBreakerStates[t]} /> : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </TableWrap>
            </>
          );
        }}
      </StateView>
    </section>
  );
}
