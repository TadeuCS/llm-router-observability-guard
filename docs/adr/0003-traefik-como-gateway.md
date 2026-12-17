# ADR-0003: Traefik como gateway e balanceador

- Status: aceito

## Contexto
Duas réplicas do backend precisam de um ponto de entrada único com health check.

## Decisão
Traefik v3.2 com provider Docker. Um router e um service `llm-router`; as duas réplicas declaram o
mesmo service e o Traefik faz o load balance com health check em `/actuator/health`. Docker socket
somente leitura; dashboard em 127.0.0.1.

## Consequências
Configuração por labels, sem arquivo extra. O socket expõe metadados do host (ver README); alternativas:
docker-socket-proxy ou provider de arquivo. Em Kubernetes, o ingress substitui o Traefik do compose.
