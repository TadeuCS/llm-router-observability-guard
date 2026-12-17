import type { ApiClient } from '../api/client';
import { breakers, guardEvents, models, summary } from './fixtures';

/** Cliente falso: cada metodo resolve com a fixture; `overrides` troca metodos (ex.: rejeitar). */
export const fakeClient = (overrides: Partial<ApiClient> = {}): ApiClient => ({
  getSummary: async () => summary,
  getModels: async (window = '24h') => ({ ...models, window }),
  getBreakers: async () => breakers,
  getGuardEvents: async () => guardEvents,
  ...overrides,
});
