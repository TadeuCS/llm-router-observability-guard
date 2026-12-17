import { useCallback, useEffect, useRef, useState } from 'react';

export type PollState<T> =
  | { status: 'loading' }
  | { status: 'error'; error: Error }
  | { status: 'success'; data: T; updatedAt: number; refreshError?: Error };

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

/**
 * Executa `fn` ao montar, quando `deps` mudam e a cada `intervalMs` (0 desliga).
 * Cada ciclo aborta o anterior (AbortController), entao uma resposta atrasada nunca sobrescreve a mais nova.
 * Se uma atualizacao falha depois de ja haver dados, eles ficam na tela com `refreshError`.
 */
export function usePolling<T>(fn: (signal: AbortSignal) => Promise<T>, intervalMs: number, deps: unknown[]) {
  const [state, setState] = useState<PollState<T>>({ status: 'loading' });
  const [tick, setTick] = useState(0);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const run = useCallback(fn, deps);
  const ctrlRef = useRef<AbortController>(undefined);
  const loadRef = useRef<() => void>(() => {});

  useEffect(() => {
    setState({ status: 'loading' });
    const load = () => {
      ctrlRef.current?.abort();
      const ctrl = new AbortController();
      ctrlRef.current = ctrl;
      // o construtor captura excecao sincrona de fn (ex.: RangeError do cliente) como rejeicao
      new Promise<T>((resolve) => resolve(run(ctrl.signal))).then(
        (data) => !ctrl.signal.aborted && setState({ status: 'success', data, updatedAt: Date.now() }),
        (e: unknown) => {
          if (ctrl.signal.aborted) return;
          const error = toError(e);
          setState((prev) => (prev.status === 'success' ? { ...prev, refreshError: error } : { status: 'error', error }));
        },
      );
    };
    loadRef.current = load;
    load();
    return () => ctrlRef.current?.abort();
  }, [run, tick]);

  useEffect(() => {
    if (intervalMs <= 0) return;
    const refresh = () => !document.hidden && loadRef.current();
    const id = setInterval(refresh, intervalMs);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      clearInterval(id);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [intervalMs, run, tick]);

  return { state, reload: () => setTick((t) => t + 1) };
}
