import type { CircuitBreakersResponse, ErrorResponse, GuardEventsResponse, MetricsSummary, ModelMetricsResponse, Window } from './types';
import { WINDOWS } from './types';

export const LIMIT = { min: 1, max: 100, def: 20 } as const;

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: string,
  ) {
    super(message);
  }
}

export function createClient(base = '', fetchImpl: typeof fetch = fetch) {
  async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
    const res = await fetchImpl(`${base}${path}`, { signal, headers: { Accept: 'application/json' } });
    if (!res.ok) {
      const err = (await res.json().catch(() => null)) as Partial<ErrorResponse> | null;
      throw new ApiError(err?.error ?? `Falha HTTP ${res.status}`, res.status, err?.code);
    }
    return (await res.json()) as T;
  }

  return {
    getSummary: (signal?: AbortSignal) => get<MetricsSummary>('/api/v1/metrics/summary', signal),
    getModels(window: Window = '24h', signal?: AbortSignal) {
      if (!WINDOWS.includes(window)) throw new RangeError(`window deve ser um de ${WINDOWS.join(', ')}`);
      return get<ModelMetricsResponse>(`/api/v1/metrics/models?window=${window}`, signal);
    },
    getBreakers: (signal?: AbortSignal) => get<CircuitBreakersResponse>('/api/v1/circuit-breakers', signal),
    async getGuardEvents(limit: number = LIMIT.def, signal?: AbortSignal) {
      if (!Number.isInteger(limit) || limit < LIMIT.min || limit > LIMIT.max) throw new RangeError(`limit deve estar entre ${LIMIT.min} e ${LIMIT.max}`);
      return get<GuardEventsResponse>(`/api/v1/guard/events?limit=${limit}`, signal);
    },
  };
}

export type ApiClient = ReturnType<typeof createClient>;
