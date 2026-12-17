import { ApiError, createClient } from './client';

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });

describe('cliente da API', () => {
  it('chama cada endpoint do contrato com o caminho certo', async () => {
    const urls: string[] = [];
    const fetchImpl = (async (u: string) => (urls.push(u), json({}))) as unknown as typeof fetch;
    const c = createClient('http://x', fetchImpl);
    await c.getSummary();
    await c.getModels('7d');
    await c.getBreakers();
    await c.getGuardEvents(5);
    expect(urls).toEqual(['http://x/api/v1/metrics/summary', 'http://x/api/v1/metrics/models?window=7d', 'http://x/api/v1/circuit-breakers', 'http://x/api/v1/guard/events?limit=5']);
  });

  it('usa a janela 24h por padrao e rejeita janela invalida', async () => {
    const urls: string[] = [];
    const c = createClient('', (async (u: string) => (urls.push(u), json({}))) as unknown as typeof fetch);
    await c.getModels();
    expect(urls[0]).toContain('window=24h');
    expect(() => c.getModels('2d' as never)).toThrow(RangeError);
  });

  it('rejeita limit nao inteiro', async () => {
    await expect(createClient('', (async () => json({})) as unknown as typeof fetch).getGuardEvents(1.5)).rejects.toThrow(RangeError);
  });

  it('converte ErrorResponse em ApiError com status e code', async () => {
    const c = createClient('', (async () => json({ error: 'limite excedido', code: 'RATE_LIMITED', traceId: null }, 429)) as unknown as typeof fetch);
    await expect(c.getSummary()).rejects.toMatchObject({ message: 'limite excedido', status: 429, code: 'RATE_LIMITED' });
    await expect(c.getSummary()).rejects.toBeInstanceOf(ApiError);
  });

  it('converte 409 IDEMPOTENCY_KEY_REUSED em ApiError com code e mensagem', async () => {
    const body = { error: 'Idempotency-Key reutilizada com outro payload', code: 'IDEMPOTENCY_KEY_REUSED', traceId: 'abc' };
    const c = createClient('', (async () => json(body, 409)) as unknown as typeof fetch);
    await expect(c.getSummary()).rejects.toMatchObject({ message: body.error, status: 409, code: 'IDEMPOTENCY_KEY_REUSED' });
  });

  it('usa mensagem generica quando o erro nao e JSON', async () => {
    const c = createClient('', (async () => new Response('<html>', { status: 502 })) as unknown as typeof fetch);
    await expect(c.getBreakers()).rejects.toMatchObject({ message: 'Falha HTTP 502', status: 502 });
  });
});
