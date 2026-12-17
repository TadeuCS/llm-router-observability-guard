# Requisitos de integração (infra <-> backend)

Itens que a infraestrutura (fase 4c) assume e que o backend (fase 4a) precisa atender.

## Probes de saúde (Kubernetes)

O `deploy/deployment.yaml` usa `/actuator/health/liveness` (liveness e startup) e
`/actuator/health/readiness` (readiness). Esses endpoints só existem se o backend habilitar:

```properties
management.endpoint.health.probes.enabled=true
```

(equivalente em `application.yml`: `management.endpoint.health.probes.enabled: true`). Sem isso os
probes retornam 404 e os pods nunca ficam prontos.

O compose local, o `HEALTHCHECK` do `backend/Dockerfile` e o health check do balanceador Traefik
também usam `/actuator/health/readiness` (`start_period` de 60s). O grupo de readiness deve ser
`readinessState,db`, sem Redis, e o de liveness apenas `livenessState`:

```properties
management.endpoint.health.group.readiness.include=readinessState,db
management.endpoint.health.group.liveness.include=livenessState
```

`management.endpoint.health.show-details` fica em `never`: `/actuator/health` é roteado publicamente e não
pode expor db, Redis nem disco (o corpo traz só `status`).

Motivo: com o Redis fora, o app continua pronto, pois rate limit e cache são fail-open.
`/actuator/health` agrega o Redis e derrubaria as duas réplicas do balanceador. Ele segue roteado
pelo Traefik para diagnóstico, e o `scripts/smoke.sh` confere os dois endpoints.
