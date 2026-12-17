import type { BreakerState } from '../api/types';

export const isOpen = (s: BreakerState) => s === 'OPEN' || s === 'FORCED_OPEN';

/** Estado do breaker: o texto carrega o significado, a cor so reforca. */
export const Badge = ({ state }: { state: BreakerState }) => (
  <span className={`badge badge-${state.toLowerCase().replace('_', '-')}`}>{state}</span>
);
