import { useState } from 'react';
import { WINDOWS, type Window } from '../api/types';
import type { ApiClient } from '../api/client';
import { formatInt, formatMs, formatPercent, formatUsd } from '../format';
import { usePolling } from '../hooks/usePolling';
import { LatencyChart } from './LatencyChart';
import { TableWrap } from './TableWrap';
import { StateView } from './StateView';

export function ModelsView({ client, pollMs }: { client: ApiClient; pollMs: number }) {
  const [window, setWindow] = useState<Window>('24h');
  const { state, reload } = usePolling((s) => client.getModels(window, s), pollMs, [client, window]);
  return (
    <section aria-labelledby="h-models">
      <div className="section-head">
        <h2 id="h-models">Latência por modelo</h2>
        <fieldset className="segmented">
          <legend>Janela de tempo</legend>
          {WINDOWS.map((w) => (
            <label key={w}>
              <input type="radio" name="window" value={w} checked={window === w} onChange={() => setWindow(w)} />
              <span>{w}</span>
            </label>
          ))}
        </fieldset>
      </div>
      <StateView state={state} onRetry={reload} isEmpty={(d) => d.models.length === 0} emptyMessage="Nenhum modelo recebeu requisições nesta janela.">
        {(d) => (
          <>
            <LatencyChart models={d.models} />
            <TableWrap label="Latência por modelo">
              <table>
                <caption>Latência por modelo ({d.window})</caption>
                <thead>
                  <tr>
                    <th scope="col">Modelo</th>
                    <th scope="col">Tier</th>
                    <th scope="col" className="num">p50</th>
                    <th scope="col" className="num">p95</th>
                    <th scope="col" className="num">Requisições</th>
                    <th scope="col" className="num">Erros</th>
                    <th scope="col" className="num">Custo</th>
                    <th scope="col" className="num">Economia</th>
                  </tr>
                </thead>
                <tbody>
                  {d.models.map((m) => (
                    <tr key={`${m.provider}/${m.model}`}>
                      <th scope="row" data-label="Modelo">
                        {m.model}
                        <span className="muted"> {m.provider}</span>
                      </th>
                      <td data-label="Tier">{m.tier}</td>
                      <td className="num" data-label="p50">{formatMs(m.p50LatencyMs)}</td>
                      <td className="num" data-label="p95">{formatMs(m.p95LatencyMs)}</td>
                      <td className="num" data-label="Requisições">{formatInt(m.requests)}</td>
                      <td className="num" data-label="Erros">
                        {formatInt(m.errors)} ({formatPercent(m.requests > 0 ? (m.errors / m.requests) * 100 : 0)})
                      </td>
                      <td className="num" data-label="Custo">{formatUsd(m.totalCostUsd)}</td>
                      <td className="num" data-label="Economia">{formatUsd(m.savingsUsd)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </TableWrap>
          </>
        )}
      </StateView>
    </section>
  );
}
