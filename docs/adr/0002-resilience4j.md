# ADR-0002: Resilience4j para retry e circuit breaker

- Status: aceito

## Contexto
Provedores externos falham de forma intermitente; é preciso evitar tempestade de retries e isolar tiers.

## Decisão
Resilience4j: Retry com backoff exponencial e jitter e um CircuitBreaker por tier (`tier0..tier3`),
com estado exposto em `/api/v1/circuit-breakers` e alerta quando abre.

## Consequências
Isolamento de falhas por tier e métricas nativas. Exige ajuste fino de limiares e testes de estado.
