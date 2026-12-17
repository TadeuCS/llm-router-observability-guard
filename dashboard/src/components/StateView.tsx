import type { ReactNode } from 'react';
import type { PollState } from '../hooks/usePolling';

interface Props<T> {
  state: PollState<T>;
  onRetry: () => void;
  isEmpty?: (data: T) => boolean;
  emptyMessage: string;
  children: (data: T) => ReactNode;
}

const time = new Intl.DateTimeFormat('pt-BR', { timeStyle: 'medium' });

/** Estados comuns das telas: carregando, erro (com retry), vazio e sucesso com carimbo de atualizacao. */
export function StateView<T>({ state, onRetry, isEmpty, emptyMessage, children }: Props<T>) {
  if (state.status === 'loading')
    return (
      <p role="status" className="state">
        <span className="spinner" aria-hidden="true" /> Carregando…
      </p>
    );
  if (state.status === 'error')
    return (
      <div role="alert" className="state state-error">
        <p>Não foi possível carregar os dados: {state.error.message}</p>
        <button type="button" onClick={onRetry}>
          Tentar novamente
        </button>
      </div>
    );
  return (
    <>
      {state.refreshError && (
        <p role="alert" className="state state-warn">
          A última atualização falhou ({state.refreshError.message}). Exibindo os dados anteriores.
        </p>
      )}
      {isEmpty?.(state.data) ? <p className="state">{emptyMessage}</p> : children(state.data)}
      <p role="status" aria-live="polite" aria-label="Última atualização" className="updated">
        Atualizado às {time.format(state.updatedAt)}
      </p>
    </>
  );
}
