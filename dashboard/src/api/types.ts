export const TIERS = ['TIER_0_COMPLEX', 'TIER_1_FAST_FREE', 'TIER_2_CODE_FREE', 'TIER_3_LOCAL'] as const;
export type LlmTier = (typeof TIERS)[number];

export const BREAKER_STATES = ['CLOSED', 'OPEN', 'HALF_OPEN', 'DISABLED', 'FORCED_OPEN', 'METRICS_ONLY'] as const;
export type BreakerState = (typeof BREAKER_STATES)[number];

export const WINDOWS = ['1h', '24h', '7d'] as const;
export type Window = (typeof WINDOWS)[number];

export interface MetricsSummary {
  totalRequests: number;
  blockedPromptInjections: number;
  fallbackCount: number;
  totalEstimatedCostUsd: number;
  totalFinopsSavingsUsd: number;
  p95LatencyMs: number;
  dailyCostUsd: number;
  dailyCostThresholdUsd: number;
  p95LatencySlaMs: number;
  circuitBreakerStates: Partial<Record<LlmTier, BreakerState>>;
  requestsByTier: Partial<Record<LlmTier, number>>;
}

export interface ModelMetric {
  provider: string;
  model: string;
  tier: LlmTier;
  requests: number;
  errors: number;
  p50LatencyMs: number;
  p95LatencyMs: number;
  totalCostUsd: number;
  savingsUsd: number;
}
export interface ModelMetricsResponse {
  window: string;
  models: ModelMetric[];
}

export interface CircuitBreakerInfo {
  name: string;
  tier: LlmTier;
  state: BreakerState;
  failureRate: number;
  slowCallRate: number;
  bufferedCalls: number;
  failedCalls: number;
  notPermittedCalls: number;
}
export interface CircuitBreakersResponse {
  breakers: CircuitBreakerInfo[];
}

export interface GuardEvent {
  traceId: string;
  rule: string;
  createdAt: string;
  promptPreview: string;
}
export interface GuardEventsResponse {
  events: GuardEvent[];
}

export interface ErrorResponse {
  error: string;
  code: string;
  traceId: string | null;
}
