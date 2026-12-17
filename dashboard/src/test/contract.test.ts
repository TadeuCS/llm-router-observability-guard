import { enumOf, queryParam, responseSchema, spec, validate } from './openapiSchema';
import { breakers, guardEvents, models, summary } from './fixtures';
import { handle } from '../../mock/app.mjs';
import { createClient } from '../api/client';
import { BREAKER_STATES, TIERS, WINDOWS } from '../api/types';

const body = (path: string) => handle(path).body;
const SUMMARY = '/api/v1/metrics/summary';
const MODELS = '/api/v1/metrics/models';
const BREAKERS = '/api/v1/circuit-breakers';
const EVENTS = '/api/v1/guard/events';
const ok = (path: string) => responseSchema(path);

describe('contrato HTTP (snapshot do openapi)', () => {
  it('le enums e parametros do snapshot', () => {
    expect(enumOf('LlmTier')).toHaveLength(4);
    expect(enumOf('BreakerState')).toContain('FORCED_OPEN');
    expect(queryParam('/api/v1/guard/events', 'limit')).toMatchObject({ minimum: 1, maximum: 100, default: 20 });
  });

  it('enums do cliente sao iguais aos do snapshot', () => {
    expect([...TIERS]).toEqual(enumOf('LlmTier'));
    expect([...BREAKER_STATES]).toEqual(enumOf('BreakerState'));
    expect([...WINDOWS]).toEqual(queryParam('/api/v1/metrics/models', 'window').enum);
  });

  it('fixtures respeitam chaves, tipos e enums do contrato', () => {
    expect(validate(ok(SUMMARY), summary, 'summary')).toEqual([]);
    expect(validate(ok(MODELS), models, 'models')).toEqual([]);
    expect(validate(ok(BREAKERS), breakers, 'breakers')).toEqual([]);
    expect(validate(ok(EVENTS), guardEvents, 'events')).toEqual([]);
  });

  it('mock responde cada endpoint no formato do contrato', () => {
    expect(validate(ok(SUMMARY), body(SUMMARY), 'summary')).toEqual([]);
    for (const w of WINDOWS) expect(validate(ok(MODELS), body(`${MODELS}?window=${w}`), 'models')).toEqual([]);
    expect(validate(ok(MODELS), body(MODELS), 'models')).toEqual([]);
    expect(validate(ok(BREAKERS), body(BREAKERS), 'breakers')).toEqual([]);
    expect(validate(ok(EVENTS), body(EVENTS), 'events')).toEqual([]);
  });

  it('mock usa window default 24h e respeita o limite de eventos', () => {
    expect((body('/api/v1/metrics/models') as { window: string }).window).toBe('24h');
    const { min, max, def } = { min: 1, max: 100, def: 20 };
    const n = (q: string) => (body(`/api/v1/guard/events${q}`) as { events: unknown[] }).events.length;
    expect(n('?limit=1')).toBe(min);
    expect(n('')).toBeLessThanOrEqual(def);
    expect(n(`?limit=${max}`)).toBeLessThanOrEqual(max);
  });

  it('mock devolve ErrorResponse em 400 e 404', () => {
    for (const [path, status] of [
      ['/api/v1/metrics/models?window=2d', 400],
      ['/api/v1/guard/events?limit=0', 400],
      ['/api/v1/guard/events?limit=101', 400],
      ['/api/v1/guard/events?limit=abc', 400],
      ['/api/v1/nao-existe', 404],
    ] as const) {
      const r = handle(path);
      expect(r.status, path).toBe(status);
      expect(validate(responseSchema(MODELS, '400'), r.body, 'erro'), path).toEqual([]);
    }
  });

  it('erro 409 IDEMPOTENCY_KEY_REUSED do chat segue o ErrorResponse do contrato', () => {
    const schema = responseSchema('/api/v1/chat/completions', '409', 'post');
    const body = { error: 'Idempotency-Key reutilizada com outro payload', code: 'IDEMPOTENCY_KEY_REUSED', traceId: 'abc' };
    expect(validate(schema, body, 'erro')).toEqual([]);
    expect(validate(schema, { code: 'IDEMPOTENCY_KEY_REUSED' }, 'erro')).not.toEqual([]);
  });

  it('mock devolve 400 ErrorResponse para URL invalida', () => {
    const r = handle('//');
    expect(r.status).toBe(400);
    expect(validate(responseSchema(MODELS, '400'), r.body, 'erro')).toEqual([]);
  });

  it('cliente respeita minimum, maximum e default de limit', async () => {
    const { minimum, maximum, default: def } = queryParam('/api/v1/guard/events', 'limit');
    const urls: string[] = [];
    const fetchImpl = (async (u: string) => (urls.push(u), new Response('{"events":[]}', { status: 200 }))) as unknown as typeof fetch;
    const client = createClient('', fetchImpl);
    await client.getGuardEvents();
    expect(urls[0]).toContain(`limit=${def}`);
    await client.getGuardEvents(minimum);
    await client.getGuardEvents(maximum);
    await expect(client.getGuardEvents(minimum! - 1)).rejects.toThrow(RangeError);
    await expect(client.getGuardEvents(maximum! + 1)).rejects.toThrow(RangeError);
  });

  it('o validador detecta tipo errado, enum invalido, campo ausente, nulo e maxLength', () => {
    const s = structuredClone(summary) as unknown as Record<string, unknown>;
    s.totalRequests = '10';
    s.p95LatencyMs = 1.5;
    delete s.dailyCostUsd;
    s.circuitBreakerStates = { TIER_0_COMPLEX: 'BROKEN' };
    s.requestsByTier = { TIER_0_COMPLEX: 1.5 };
    expect(validate(ok(SUMMARY), s, 'summary')).toEqual([
      'summary.dailyCostUsd: campo obrigatorio ausente',
      'summary.totalRequests: esperado integer, veio string',
      'summary.circuitBreakerStates.TIER_0_COMPLEX: valor "BROKEN" fora do enum',
      'summary.requestsByTier.TIER_0_COMPLEX: esperado integer, veio number',
    ]);
    const event = { traceId: null, rule: 'r', createdAt: 'x', promptPreview: 'x'.repeat(81) };
    expect(validate(ok(EVENTS), { events: [event] }, 'events')).toEqual([
      'events.events[0].traceId: nulo nao permitido',
      'events.events[0].promptPreview: maior que maxLength 80',
    ]);
    expect(validate(responseSchema(MODELS, '400'), { error: 'e', code: 'c', traceId: null }, 'erro')).toEqual([]);
    expect(validate(ok(EVENTS), { events: {} }, 'events')).toEqual(['events.events: esperado array, veio object']);
    expect(validate(ok(EVENTS), [], 'events')).toEqual(['events: esperado object, veio array']);
    expect(spec.paths['/api/v1/chat/completions']).toBeDefined();
  });
});
