const usd2 = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'USD' });
const usd4 = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'USD', minimumFractionDigits: 4, maximumFractionDigits: 4 });
const dec = (max: number) => new Intl.NumberFormat('pt-BR', { maximumFractionDigits: max });

export const formatUsd = (v: number) => (v > 0 && v < 0.01 ? usd4 : usd2).format(v);
export const formatMs = (v: number) => (v >= 1000 ? `${dec(2).format(v / 1000)} s` : `${dec(0).format(v)} ms`);
/** Resilience4j devolve -1 enquanto nao ha chamadas suficientes para calcular a taxa. */
export const formatPercent = (v: number) => (v < 0 ? 'n/d' : `${dec(1).format(v)}%`);
export const formatInt = (v: number) => dec(0).format(v);

const dt = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'medium', timeZone: 'UTC' });
export const formatDateTime = (iso: string) => `${dt.format(new Date(iso)).replace(', ', ' ')} UTC`;
