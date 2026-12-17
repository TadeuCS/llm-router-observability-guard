import { readFileSync } from 'node:fs';

const css = readFileSync('src/styles.css', 'utf8');

function tokens(selectorStart: string): Record<string, string> {
  const block = css.split('}').find((b) => b.trimStart().startsWith(selectorStart)) ?? '';
  return Object.fromEntries([...block.matchAll(/--([\w-]+):\s*(#[0-9a-f]{6})/gi)].map((m) => [m[1]!, m[2]!]));
}

function luminance(hex: string) {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)) as [number, number, number];
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
export const contrast = (a: string, b: string) => {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x) as [number, number];
  return (hi + 0.05) / (lo + 0.05);
};

// Pares texto/fundo realmente usados em styles.css.
const pairs: [string, string][] = [
  ['text', 'bg'], ['text', 'surface'], ['text', 'surface-2'], ['muted', 'bg'], ['muted', 'surface'], ['muted', 'surface-2'],
  ['on-accent', 'accent'], ['accent', 'surface'], ['ok', 'ok-bg'], ['warn', 'warn-bg'], ['danger', 'danger-bg'], ['danger', 'surface'],
  ['off', 'off-bg'], ['info', 'info-bg'], ['danger', 'bg'], ['warn', 'surface'],
];

describe('contraste de cores (WCAG AA >= 4,5:1)', () => {
  it('calcula a razao de contraste corretamente', () => {
    expect(contrast('#000000', '#ffffff')).toBeCloseTo(21, 0);
    expect(contrast('#777777', '#ffffff')).toBeLessThan(4.5);
  });

  it.each([[':root,', 'claro'], [":root[data-theme='dark']", 'escuro']])('tema %# (%s): todos os pares usados passam', (sel) => {
    const t = tokens(sel);
    for (const [fg, bg] of pairs) expect(contrast(t[fg]!, t[bg]!), `${fg} sobre ${bg}`).toBeGreaterThanOrEqual(4.5);
  });

  it('barras do grafico tem contraste >= 3:1 com a superficie (elementos graficos)', () => {
    for (const sel of [':root,', ":root[data-theme='dark']"]) {
      const t = tokens(sel);
      expect(contrast(t['bar-p50']!, t['surface']!)).toBeGreaterThanOrEqual(3);
      expect(contrast(t['bar-p95']!, t['surface']!)).toBeGreaterThanOrEqual(3);
    }
  });
});
