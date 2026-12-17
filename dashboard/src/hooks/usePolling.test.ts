import { act, renderHook } from '@testing-library/react';
import { usePolling } from './usePolling';

function deferred<T>() {
  let resolve!: (v: T) => void;
  let reject!: (e: unknown) => void;
  const promise = new Promise<T>((res, rej) => ((resolve = res), (reject = rej)));
  return { promise, resolve, reject };
}
const flush = () => act(async () => {});

describe('usePolling', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('comeca em loading e passa a success com os dados', async () => {
    const { result } = renderHook(() => usePolling(async () => 'a', 1000, []));
    expect(result.current.state.status).toBe('loading');
    await flush();
    expect(result.current.state).toMatchObject({ status: 'success', data: 'a' });
  });

  it('repete a chamada a cada intervalo', async () => {
    const fn = vi.fn(async () => 'x');
    renderHook(() => usePolling(fn, 1000, []));
    await flush();
    await act(async () => void vi.advanceTimersByTime(3000));
    expect(fn).toHaveBeenCalledTimes(4);
  });

  it('nao faz polling com intervalo 0', async () => {
    const fn = vi.fn(async () => 'x');
    renderHook(() => usePolling(fn, 0, []));
    await flush();
    await act(async () => void vi.advanceTimersByTime(60_000));
    expect(fn).toHaveBeenCalledTimes(1);
  });

  it('aborta a requisicao anterior e ignora resposta atrasada (sem corrida)', async () => {
    const calls: { signal: AbortSignal; d: ReturnType<typeof deferred<string>> }[] = [];
    const fn = (signal: AbortSignal) => {
      const d = deferred<string>();
      calls.push({ signal, d });
      return d.promise;
    };
    const { result } = renderHook(() => usePolling(fn, 1000, []));
    await act(async () => void vi.advanceTimersByTime(1000));
    expect(calls).toHaveLength(2);
    expect(calls[0]!.signal.aborted).toBe(true);
    await act(async () => calls[1]!.d.resolve('novo'));
    await act(async () => calls[0]!.d.resolve('velho'));
    expect(result.current.state).toMatchObject({ status: 'success', data: 'novo' });
  });

  it('mostra erro na primeira carga', async () => {
    const { result } = renderHook(() => usePolling(async () => Promise.reject(new Error('boom')), 0, []));
    await flush();
    expect(result.current.state).toMatchObject({ status: 'error' });
    expect(result.current.state.status === 'error' && result.current.state.error.message).toBe('boom');
  });

  it('normaliza rejeicao que nao e Error', async () => {
    const { result } = renderHook(() => usePolling(async () => Promise.reject('texto'), 0, []));
    await flush();
    expect(result.current.state.status === 'error' && result.current.state.error.message).toBe('texto');
  });

  it('mantem os dados antigos quando uma atualizacao falha', async () => {
    let n = 0;
    const fn = async () => {
      if (n++ === 0) return 'ok';
      throw new Error('falhou');
    };
    const { result } = renderHook(() => usePolling(fn, 1000, []));
    await flush();
    await act(async () => void vi.advanceTimersByTime(1000));
    expect(result.current.state).toMatchObject({ status: 'success', data: 'ok' });
    expect(result.current.state.status === 'success' && result.current.state.refreshError?.message).toBe('falhou');
  });

  it('limpa o erro de atualizacao quando a proxima chamada funciona', async () => {
    let n = 0;
    const fn = async () => {
      if (n++ === 1) throw new Error('falhou');
      return 'ok' + n;
    };
    const { result } = renderHook(() => usePolling(fn, 1000, []));
    await flush();
    await act(async () => void vi.advanceTimersByTime(1000));
    await act(async () => void vi.advanceTimersByTime(1000));
    expect(result.current.state.status === 'success' && result.current.state.refreshError).toBeUndefined();
  });

  it('reload volta a loading e busca de novo', async () => {
    const fn = vi.fn(async () => 'x');
    const { result } = renderHook(() => usePolling(fn, 0, []));
    await flush();
    act(() => result.current.reload());
    expect(result.current.state.status).toBe('loading');
    await flush();
    expect(fn).toHaveBeenCalledTimes(2);
  });

  it('aborta ao desmontar', async () => {
    let sig!: AbortSignal;
    const { unmount } = renderHook(() => usePolling((s) => ((sig = s), new Promise<string>(() => {})), 1000, []));
    unmount();
    expect(sig.aborted).toBe(true);
  });

  it('nao dispara polling enquanto a aba esta oculta', async () => {
    const fn = vi.fn(async () => 'x');
    renderHook(() => usePolling(fn, 1000, []));
    await flush();
    const spy = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    await act(async () => void vi.advanceTimersByTime(3000));
    expect(fn).toHaveBeenCalledTimes(1);
    spy.mockRestore();
  });

  it('atualiza imediatamente quando a aba volta a ficar visivel', async () => {
    const fn = vi.fn(async () => 'x');
    renderHook(() => usePolling(fn, 60_000, []));
    await flush();
    expect(fn).toHaveBeenCalledTimes(1);
    await act(async () => void document.dispatchEvent(new Event('visibilitychange')));
    expect(fn).toHaveBeenCalledTimes(2);
    const spy = vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
    await act(async () => void document.dispatchEvent(new Event('visibilitychange')));
    expect(fn).toHaveBeenCalledTimes(2);
    spy.mockRestore();
  });

  it('transforma excecao sincrona de fn em erro de estado', async () => {
    const { result } = renderHook(() =>
      usePolling(() => {
        throw new RangeError('janela invalida');
      }, 0, []),
    );
    await flush();
    expect(result.current.state.status === 'error' && result.current.state.error.message).toBe('janela invalida');
  });

  it('ignora a rejeicao de uma chamada abortada ao desmontar', async () => {
    const d = deferred<string>();
    const { result, unmount } = renderHook(() => usePolling(() => d.promise, 0, []));
    unmount();
    d.reject(new Error('tarde demais'));
    await flush();
    expect(result.current.state.status).toBe('loading');
  });
});
