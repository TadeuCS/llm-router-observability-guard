# Requisitos de integração (infra <-> backend)

Itens que a infraestrutura (fase 4c) assume e que o backend (fase 4a) precisa atender.

## Probes de saúde (Kubernetes)

O `deploy/deployment.yaml` usa `/actuator/health/liveness` (liveness e startup) e
`/actuator/health/readiness` (readiness). Esses endpoints só existem se o backend habilitar:

```properties
management.endpoint.health.probes.enabled=true
```

(equivalente em `application.yml`: `management.endpoint.health.probes.enabled: true`). Sem isso os
probes retornam 404 e os pods nunca ficam prontos. O compose local continua usando
`/actuator/health`.
