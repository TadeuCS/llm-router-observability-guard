# LLM Router, Observability & Guardrails

![CI](https://github.com/TadeuCS/llm-router-observability-guard/actions/workflows/ci-cd.yml/badge.svg?branch=main)
![backend tests](https://img.shields.io/badge/backend%20tests-130%20passing-brightgreen)
![backend coverage](https://img.shields.io/badge/backend%20coverage-95.9%25-brightgreen)
![dashboard tests](https://img.shields.io/badge/dashboard%20tests-72%20passing-brightgreen)
![dashboard coverage](https://img.shields.io/badge/dashboard%20coverage-100%25-brightgreen)
![Java](https://img.shields.io/badge/Java-21-blue)
![Node](https://img.shields.io/badge/Node-22-blue)

Gateway em Java/Spring Boot que roteia chamadas de chat entre provedores de LLM por tier de custo e qualidade, com fallback, guardrails e observabilidade, e um painel React para acompanhar tudo.

> Badges estáticos, atualizados manualmente a partir da última medição local em 2026-12-17 (antes da reescrita do histórico; o SHA original não existe mais):
> `cd backend && mvn -B -ntp verify` (cobertura de linhas JaCoCo, `target/site/jacoco/jacoco.csv`) e
> `cd dashboard && npx vitest run --coverage` (linhas). O gate de CI exige >= 90% nos dois.

## Em 30 segundos

- **Problema:** provedores de LLM diferem em custo, latência e disponibilidade, e a maioria das tarefas não precisa do modelo mais caro.
- **Solução:** 4 tiers (pago complexo, rápido gratuito, código gratuito, local). O `taskType` define a ordem; 429, 5xx, timeout ou circuit aberto avançam ao próximo tier.
- **Guardrails:** detector heurístico de prompt injection na entrada (403), redação de e-mail, CPF e chaves de API na saída, rate limit por cliente e cache idempotente, ambos em Redis e fail-open.
- **Observabilidade:** auditoria em PostgreSQL, métricas (p50/p95, custo, economia FinOps contra o Tier 0), estado dos circuit breakers e alertas (Discord/LangSmith).
- **Entrega:** compose local com Traefik e 2 réplicas, manifestos GitOps para ArgoCD, pipelines GitHub Actions (verde na `main`, veja "Estado e limitações") e GitLab CI (nunca executado em runner real).

## Destaques de engenharia

| Decisão | Por que importa | Evidência |
|---|---|---|
| Roteamento por tiers com fallback | Reduz custo e melhora disponibilidade; tier sem chave é pulado como `DISABLED`, sem contar como falha | [ADR-0001](docs/adr/0001-roteamento-por-tiers-e-fallback.md), [`RoutingMatrix.java`](backend/src/main/java/com/tadeu/llmrouter/service/RoutingMatrix.java) |
| Retry com backoff e jitter + circuit breaker por tier | Evita tempestade de retries; 4xx de configuração não derruba o breaker | [ADR-0002](docs/adr/0002-resilience4j.md), [`backend/README.md`](backend/README.md) |
| Router do Traefik em arquivo, health check em readiness | Com o router nas labels de uma réplica, a queda dela tirava o gateway do ar; com Redis fora o agregado `/actuator/health` removeria as duas réplicas | [ADR-0003](docs/adr/0003-traefik-como-gateway.md), [`traefik/dynamic/routes.yml`](traefik/dynamic/routes.yml) |
| `X-Forwarded-For` só do proxy confiável | Cadeia lida da direita para a esquerda; entradas forjadas não vencem | [`ClientIpResolver.java`](backend/src/main/java/com/tadeu/llmrouter/web/ClientIpResolver.java) |
| Flyway com `ddl-auto: validate` | Schema auditável e seguro com várias réplicas | [ADR-0004](docs/adr/0004-flyway-no-lugar-de-ddl-auto.md), [`db/migration`](backend/src/main/resources/db/migration) |
| Deploy GitOps | O CI só atualiza a tag da imagem; sem credenciais do cluster no CI; rollback por `git revert` | [ADR-0005](docs/adr/0005-deploy-gitops.md), [`scripts/gitops-bump-tag.sh`](scripts/gitops-bump-tag.sh) |
| Contrato HTTP como fonte da verdade | O dashboard consome só o OpenAPI; os testes dele usam um snapshot do contrato (`dashboard/src/test/openapi.snapshot.yaml`) | [`backend/openapi.yaml`](backend/openapi.yaml), [`docs/INTEGRATION.md`](docs/INTEGRATION.md) |
| Testes de infra | Compose, Dockerfiles, CI e manifestos validados por testes automatizados | [`scripts/test/test_infra.py`](scripts/test/test_infra.py) |

## Arquitetura

```mermaid
flowchart LR
  C[Cliente] --> T[Traefik :80]
  T --> A1[app-1]
  T --> A2[app-2]
  A1 & A2 --> R[(Redis: rate limit + idempotência)]
  A1 & A2 --> P[(PostgreSQL: auditoria)]
  A1 & A2 --> L[LocalStack: SSM/Secrets]
  A1 & A2 --> T0[Tier 0 Anthropic]
  A1 & A2 --> T1[Tier 1 Gemini/Groq]
  A1 & A2 --> T2[Tier 2 OpenRouter/Groq código]
  A1 & A2 --> T3[Tier 3 Local Ollama/vLLM]
  A1 & A2 -.alertas.-> D[Discord / LangSmith]
  UI[Dashboard nginx :3000] --> T
```

O Traefik balanceia duas réplicas stateless do backend. Estado compartilhado fica em Redis (rate limit e idempotência) e PostgreSQL (auditoria). O fluxo detalhado de uma requisição está em [`backend/README.md`](backend/README.md) e as regras de arquitetura em [`ARCHITECTURE.md`](ARCHITECTURE.md).

### Matriz de roteamento (`taskType` -> ordem de tiers)

| taskType | Ordem |
|---|---|
| classification, extraction, triage | T1 -> T2 -> T3 -> T0 |
| code, summarization | T2 -> T1 -> T3 -> T0 |
| reasoning, review | T0 -> T1 -> T2 -> T3 |
| general (padrão) | T1 -> T2 -> T0 -> T3 |

`preferredTier` vem primeiro. Tier sem chave (ou `LLM_LOCAL_ENABLED=false`) é pulado e conta como
DISABLED. 429/5xx/timeout/circuit aberto aciona o próximo tier (`fallbackTriggered=true`).

## Stack

| Camada | Tecnologia |
|---|---|
| Backend | Java 21, Spring Boot 3, Resilience4j, Flyway, JaCoCo |
| Dashboard | React, Vite, TypeScript, Vitest, nginx |
| Dados | PostgreSQL (auditoria), Redis (rate limit e idempotência) |
| Gateway e infra | Traefik, Docker Compose, LocalStack, manifestos Kubernetes, ArgoCD |
| CI/CD | GitHub Actions, GitLab CI |
| Segurança | gitleaks e semgrep no CI; hadolint, shellcheck, actionlint e zizmor localmente via Docker |

## Como rodar

```bash
cp .env.example .env            # ajuste portas/chaves; nunca commite o .env
docker compose up -d            # traefik, app-1, app-2, postgres, redis, localstack
docker compose --profile ui up -d   # inclui o dashboard (http://127.0.0.1:3000)
scripts/smoke.sh                # health, chat benigno, injeção (403), métricas
docker compose down             # -v remove também os volumes
```

Consumo de memória (limites): apps 512m cada, postgres 256m, redis 128m, localstack 768m,
traefik 128m (~2,4 GB no total). Em máquinas pequenas, suba por partes.

### Portas (todas em 127.0.0.1; configuráveis no `.env`)

| Serviço | Padrão | Variável |
|---|---|---|
| Gateway (Traefik) | 80 | `HTTP_PORT` |
| Dashboard do Traefik | 8090 | `TRAEFIK_DASHBOARD_PORT` |
| PostgreSQL | 5432 | `POSTGRES_PORT` |
| Redis | 6379 | `REDIS_PORT` |
| LocalStack | 4566 | `LOCALSTACK_PORT` |
| Dashboard UI (profile `ui`) | 3000 | `DASHBOARD_PORT` |

Variáveis completas e comentadas em [`.env.example`](.env.example). A senha padrão do Postgres é
**apenas de desenvolvimento**.

## Testes e evidências

```bash
python3 -m pip install pyyaml
python3 -m unittest discover -s scripts/test -p 'test_*.py'   # compose, Dockerfile, CI, manifestos
bash scripts/test/test_smoke.sh                                # smoke contra servidor fake
cd backend && mvn -B -ntp verify                                # testes Java + JaCoCo (check >= 90%)
cd dashboard && npm run lint && npm run test:coverage           # lint, testes e cobertura (threshold 90%)
```

Linters usados localmente via Docker: `hadolint/hadolint`, `koalaman/shellcheck`,
`rhysd/actionlint`, `ghcr.io/zizmorcore/zizmor`, `zricethezav/gitleaks`, `semgrep/semgrep`.

## CI/CD

- **GitHub Actions** (`.github/workflows/ci-cd.yml`): build+testes+JaCoCo (>= 90%), lint+testes+cobertura do dashboard (>= 90%), testes de infra, SAST
  (gitleaks, semgrep) e, na `main`, deploy **emulado** (compose + LocalStack + smoke). Actions
  pinadas por SHA, `permissions: contents: read`, `persist-credentials: false`. Cada job de teste
  publica testes e cobertura no Step Summary (`scripts/ci/summary.py`) e envia o relatório como artifact.
- **GitLab CI** (`.gitlab-ci.yml`): build -> test -> sast (semgrep, gitleaks, SonarQube opcional) ->
  package (push da imagem) -> gitops (atualiza a tag em `deploy/deployment.yaml` no repo GitOps via
  `scripts/gitops-bump-tag.sh`, que falha se o container `backend` não for encontrado e sai com 0,
  sem commit, se a tag já estiver atualizada). Sem regex de `coverage` no GitLab: o `jacoco:report`
  não imprime o total no log; a cobertura fica no artefato `target/site/jacoco` e no SonarQube.
- **ArgoCD**: `deploy/argocd/application.yaml` sincroniza `deploy/` (Deployment, Service, HPA, PDB)
  no cluster (Rancher/OCI). Ver [ADR-0005](docs/adr/0005-deploy-gitops.md). Os manifestos são
  exemplos: registry, repo GitOps e o Secret `llm-router-secrets` precisam ser ajustados.
  Os probes usam `/actuator/health/liveness` e `/readiness`: o backend precisa habilitar
  `management.endpoint.health.probes.enabled=true` (ver [docs/INTEGRATION.md](docs/INTEGRATION.md)).
  O compose, o `HEALTHCHECK` da imagem e o balanceador Traefik usam `/actuator/health/readiness`
  (sem Redis: com ele fora o app continua pronto, pois rate limit e cache são fail-open; o
  `/actuator/health` agregado derrubaria as duas réplicas). O `scripts/smoke.sh` confere ambos.
- **Imagem Node do dashboard**: `dashboard/Dockerfile` usa `node:22-alpine` (flutuante, exigência
  mínima Node 22.12 coberta por teste). Não foi fixada em 22.x porque o Docker Hub respondeu 429 ao
  validar a tag; para fixar, rode `docker manifest inspect node:22.<minor>.<patch>-alpine` logado e
  troque a tag (idealmente por digest). O `GITOPS_DEPLOY_TOKEN` do job `gitops` deve ser variável
  **masked** e **protected** (a branch padrão precisa ser protegida).

## Estado e limitações

- O Traefik monta `/var/run/docker.sock` **somente leitura**, mas isso ainda expõe metadados de
  todos os containers do host a quem comprometer o Traefik. Alternativas: `tecnativa/docker-socket-proxy`
  ou provider de arquivo (rotas estáticas). Aceitável apenas em ambiente local.
- O router do gateway fica em `traefik/dynamic/routes.yml` (provider de arquivo, montado somente
  leitura e recarregado a quente), apontando para o service `llm-router@docker`. Assim o roteamento
  não depende de nenhuma réplica estar saudável. Ver [ADR-0003](docs/adr/0003-traefik-como-gateway.md).
- `X-Forwarded-For` só é aceito do Traefik: a rede `llm-router-net` tem sub-rede fixa `172.28.0.0/24`,
  o Traefik fica em `172.28.0.2` e os apps recebem `LLM_ROUTER_TRUSTED_PROXIES=172.28.0.2/32`
  (padrão do backend: só loopback). No cluster, use o CIDR do ingress (ver `deploy/deployment.yaml`).
- `/actuator/health` é público via Traefik e não expõe detalhes (`show-details: never`).
- Dashboard do Traefik (`--api.insecure=true`) sem autenticação: só em 127.0.0.1.
- Sem TLS no compose; em produção termine TLS no ingress.
- CI executado no GitHub Actions: `ci-cd` verde na `main` em 2026-12-17, commit `af19875`, com os jobs Build e testes (backend), Lint, testes e cobertura (dashboard), Testes de infraestrutura, SAST e segredos e Deploy emulado (compose + LocalStack).
- Nada foi publicado nem implantado: o deploy é apenas emulado (compose + LocalStack) e o pipeline do GitLab nunca rodou em runner real (o YAML só passou em parser YAML). Os números dos badges seguem sendo a medição local.
- Nenhum segredo no repositório; chaves via `.env` (local) ou Secret do cluster.
- Backlog: painel em Flutter, docker-socket-proxy por padrão, TLS, Sealed Secrets.

## Estrutura

```text
backend/     roteador Spring Boot, openapi.yaml, migrações Flyway
dashboard/   painel React (Vite), servido por nginx
deploy/      manifestos Kubernetes e Application do ArgoCD
traefik/     configuração dinâmica do gateway
scripts/     smoke test, gitops-bump-tag.sh, testes de infra, resumo de CI
docs/        ADRs (docs/adr) e requisitos de integração (INTEGRATION.md)
```

Documentos: [`GUIDELINES.md`](GUIDELINES.md), [`ARCHITECTURE.md`](ARCHITECTURE.md), [`docs/adr/`](docs/adr/), [`dashboard/README.md`](dashboard/README.md).

Autor: Tadeu Sousa.
