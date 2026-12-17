import { useId } from 'react';
import type { ModelMetric } from '../api/types';
import { formatMs } from '../format';

const W = 360;
const LABEL_W = 30;
const BAR_MAX = 250;
const ROW_H = 76;

/** Barras horizontais p50/p95 por modelo, em SVG puro. A tabela ao lado e a alternativa textual. */
export function LatencyChart({ models }: { models: ModelMetric[] }) {
  const descId = useId();
  const max = Math.max(...models.map((m) => m.p95LatencyMs), 1);
  const width = (v: number) => Math.max(2, (v / max) * BAR_MAX);
  return (
    <figure className="chart">
      <svg viewBox={`0 0 ${W} ${models.length * ROW_H}`} role="img" aria-label="Gráfico de latência p50 e p95 por modelo" aria-describedby={descId}>
        {models.map((m, i) => (
          <g key={`${m.provider}/${m.model}`} transform={`translate(0 ${i * ROW_H})`}>
            <text x="0" y="14" className="chart-label">
              {m.model.length > 34 ? `${m.model.slice(0, 33)}…` : m.model}
            </text>
            {([['p50', m.p50LatencyMs], ['p95', m.p95LatencyMs]] as const).map(([p, v], j) => (
              <g key={p} transform={`translate(0 ${24 + j * 22})`}>
                <text x="0" y="12" className="chart-axis">
                  {p}
                </text>
                <rect data-percentile={p} x={LABEL_W} y="0" height="16" rx="3" width={width(v)} className={`bar bar-${p}`} />
                <text x={LABEL_W + width(v) + 6} y="12" className="chart-value">
                  {formatMs(v)}
                </text>
              </g>
            ))}
          </g>
        ))}
      </svg>
      <figcaption id={descId} className="sr-only">
        Os mesmos valores estão na tabela abaixo.
      </figcaption>
    </figure>
  );
}
