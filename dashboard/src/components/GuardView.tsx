import { LIMIT, type ApiClient } from '../api/client';
import { formatDateTime } from '../format';
import { usePolling } from '../hooks/usePolling';
import { StateView } from './StateView';

export function GuardView({ client, pollMs }: { client: ApiClient; pollMs: number }) {
  const { state, reload } = usePolling((s) => client.getGuardEvents(LIMIT.def, s), pollMs, [client]);
  return (
    <section aria-labelledby="h-guard">
      <h2 id="h-guard">Eventos do guard</h2>
      <StateView state={state} onRetry={reload} isEmpty={(d) => d.events.length === 0} emptyMessage="Nenhuma tentativa de injection registrada.">
        {(d) => (
          <div className="table-wrap">
            <table>
              <caption>Eventos do guard (últimos {d.events.length})</caption>
              <thead>
                <tr>
                  <th scope="col">Quando</th>
                  <th scope="col">Regra</th>
                  <th scope="col">Prompt (prévia)</th>
                  <th scope="col">Trace</th>
                </tr>
              </thead>
              <tbody>
                {d.events.map((e) => (
                  <tr key={e.traceId}>
                    <td>{formatDateTime(e.createdAt)}</td>
                    <td>
                      <code>{e.rule}</code>
                    </td>
                    <td className="preview">{e.promptPreview}</td>
                    <td>
                      <code>{e.traceId}</code>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </StateView>
    </section>
  );
}
