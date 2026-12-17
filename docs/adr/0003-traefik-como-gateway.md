# ADR-0003: Traefik como gateway e balanceador

- Status: aceito

## Contexto
Duas réplicas do backend precisam de um ponto de entrada único com health check.

## Decisão
Traefik v3.2 com dois providers. O provider Docker descobre as réplicas: ambas declaram, com labels
idênticas, apenas `traefik.enable=true` e o service `llm-router` (porta e health check em
`/actuator/health/readiness`). O único router (`PathPrefix(/api)` ou `/actuator/health`, entrypoint `web`) é
definido em `traefik/dynamic/routes.yml` (provider de arquivo, montado somente leitura, com
`watch`) e aponta para `llm-router@docker`. Docker socket somente leitura; dashboard em 127.0.0.1.

**Motivo:** com o router nas labels de só uma réplica (app-1), o provider Docker descarta containers
unhealthy; se o app-1 caísse, o router sumia mesmo com o app-2 saudável, anulando a alta
disponibilidade. No arquivo, o router independe do estado de qualquer réplica.

**Health check em readiness:** `/actuator/health` agrega o Redis. Com o Redis fora o app segue apto a
atender (rate limit e cache são fail-open), mas o agregado ficaria `DOWN` e o Traefik removeria as
duas réplicas do balanceador. Readiness (`readinessState,db`) reflete só o que impede de servir.
`/actuator/health` continua roteado para diagnóstico.

## Consequências
Um arquivo extra de configuração dinâmica. O socket expõe metadados do host (ver README); alternativas:
docker-socket-proxy ou provider de arquivo. Em Kubernetes, o ingress substitui o Traefik do compose.
