import { formatDateTime, formatMs, formatPercent, formatUsd } from './format';

describe('formatadores', () => {
  it('formata dolares com 2 casas e 4 para valores muito pequenos', () => {
    expect(formatUsd(3.4)).toBe('US$\u00a03,40');
    expect(formatUsd(0)).toBe('US$\u00a00,00');
    expect(formatUsd(0.0042)).toBe('US$\u00a00,0042');
  });

  it('formata latencia em ms ou segundos', () => {
    expect(formatMs(420)).toBe('420 ms');
    expect(formatMs(1840)).toBe('1,84 s');
  });

  it('formata percentual e trata o valor -1 (sem amostras) como indisponivel', () => {
    expect(formatPercent(62.5)).toBe('62,5%');
    expect(formatPercent(-1)).toBe('n/d');
  });

  it('formata data e hora em UTC fixo para ser estavel', () => {
    expect(formatDateTime('2026-12-16T14:02:11Z')).toBe('16/12/2026 14:02:11 UTC');
  });
});
