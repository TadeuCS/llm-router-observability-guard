# Backend — núcleo do roteador

Spring Boot 3 / Java 21. Roteia prompts entre 4 tiers de LLM com fallback, guardrails, cache idempotente,
rate limit, telemetria e alertas. Contrato HTTP em [`openapi.yaml`](openapi.yaml) (fonte da verdade, consumida pelo dashboard).

## Fluxo de uma requisição

```mermaid
flowchart TD
    C[Cliente] -->|POST /api/v1/chat/completions| V{Prompt <= limite de bytes?}
    V -- não --> E400[400 PROMPT_TOO_LARGE]
    V -- sim --> RL{Rate limit Redis}
    RL -- excedido --> E429[429 RATE_LIMITED + Retry-After]
    RL -- ok --> G{Guard de prompt injection}
    G -- bloqueado --> E403[403 PROMPT_INJECTION_BLOCKED<br/>auditoria + alerta Discord]
    G -- ok --> I{Cache idempotente Redis}
    I -- hit --> R200C[200 cachedIdempotent=true, custo 0]
    I -- miss --> M[Matriz de roteamento por taskType]
    M --> T[Tier N habilitado?]
    T -- desabilitado --> M
    T -- sim --> CB{Circuit breaker tierN}
    CB -- aberto --> M
    CB -- fechado --> P[Retry exponencial + jitter por cliente]
    P -- falha 429/5xx/timeout --> M
    P -- sucesso --> S[Sanitiza saída PII/chaves]
    S --> A[Auditoria Postgres + cache + trace LangSmith]
    A --> R200[200 ChatCompletionResponse]
    M -- todos falharam --> E502[502 ALL_PROVIDERS_FAILED]
```

### Ordem dos tiers por `taskType`

| taskType | ordem |
|---|---|
| classification, extraction, triage | T1, T2, T3, T0 |
| code, summarization | T2, T1, T3, T0 |
| reasoning, review | T0, T1, T2, T3 |
| general (e desconhecidos) | T1, T2, T0, T3 |

`preferredTier` vem primeiro. Tier sem chave (ou `local-enabled=false`) é pulado e aparece como `DISABLED`; não conta como falha.
`maxBudgetUsd` pula tiers cujo custo estimado só da entrada já excede o orçamento (a saída é desconhecida antes da chamada).

## Decisões

- **Retry + circuit breaker**: cada cliente é chamado com Retry (só erros retentáveis: 429, 5xx, IO; 4xx não retenta) e
  backoff exponencial com jitter; os clientes de um tier (Anthropic → Gemini; modelos do OpenRouter na ordem configurada)
  formam o fallback interno; o tier inteiro fica atrás de um circuit breaker (`tier0`..`tier3`). Falha de um cliente que
  é coberta por outro do mesmo tier não é auditada como erro.
  - **200 malformado** (HTML, JSON ilegível, corpo vazio, campo esperado ausente) vira `ProviderException` **não retentável**:
    o corpo é determinístico, repetir não ajuda; o roteador passa ao próximo cliente/tier e audita a falha. O corpo nunca entra na mensagem.
  - **429 não é retentado** no mesmo modelo: passa direto ao próximo modelo/tier. Pior caso de chamadas por tier: 429 em tudo = 1 chamada
    por modelo (5 no Tier 2); 5xx/timeout em tudo = 3 tentativas por modelo (15 no Tier 2), cada uma limitada por `read-timeout-ms` + backoff.
  - **4xx não retentável (400/401/404)** é `ProviderClientErrorException` e é ignorado pelos breakers (`ignoreExceptions` no YAML):
    é configuração/requisição ruim, não saúde do provedor. 429 e 5xx continuam contando.
- **Identidade do cliente**: `X-Client-Id` (se enviado) ou o IP real. Atrás do Traefik o IP vem de `X-Forwarded-For`, aceito **só** quando
  o peer direto está em `llm.router.trusted-proxies` (IPs/CIDRs; padrão: só loopback; o compose define `LLM_ROUTER_TRUSTED_PROXIES=172.28.0.2/32`, o IP fixo do Traefik;
  lista vazia = nunca confia no cabeçalho). A cadeia é lida da direita para a esquerda pulando proxies confiáveis, então entradas forjadas à
  esquerda não vencem. **`X-Client-Id` continua falsificável** (só identifica clientes bem-comportados) e, **atrás de um proxy não
  confiável** (ou com lista de confiança larga demais), `X-Forwarded-For` também é: nesses casos aplique o limite real no proxy.
- **Rate limit**: janela deslizante em ZSET do Redis por cliente (ver acima). **Fail-open**: se o Redis cair, a requisição passa,
  com log e métrica `llm.ratelimit.failopen` (disponibilidade do roteador vale mais que throttling estrito). O check-then-add não é
  atômico: rajadas concorrentes podem exceder o limite em poucas requisições (aceitável para proteção contra abuso).
- O rate limit roda **antes** do guard: prompts bloqueados também consomem cota.
- **Idempotência**: escopo por cliente; chave = hash de cliente + (`Idempotency-Key` ou impressão digital do payload), TTL `idempotency-ttl-seconds`.
  A entrada guarda a impressão digital do payload (prompt, taskType, preferredTier, maxBudgetUsd). A **mesma `Idempotency-Key` com outro payload
  devolve `409 IDEMPOTENCY_KEY_REUSED`** (decisão: mais seguro que tratar como miss, que executaria o pedido duas vezes sob a mesma chave, e que
  repetir a primeira resposta, que vazaria conteúdo entre pedidos diferentes). Entradas em formato antigo são descartadas como miss. Também
  fail-open (`llm.cache.failopen`). Respostas repetidas não geram nova linha de auditoria.
- **Percentis**: nearest-rank (posto = ceil(p·n)), calculados no banco buscando só a linha do posto (página de tamanho 1);
  nada é carregado em memória. O `p95LatencyMs` do resumo (e a verificação de SLA do `SlaMonitor`) considera só a janela
  `llm.router.metrics-window` (padrão `24h`, ou `LLM_ROUTER_METRICS_WINDOW`), filtrando por `created_at >= :since` com `idx_audit_created_at`;
  os totais do resumo (`totalRequests`, custo, economia, `requestsByTier`) continuam acumulados desde sempre (agregações sem ordenação).
  Não há índice composto novo: a ordenação por latência é limitada pela janela e H2 (testes) não suporta índice parcial.
- **Auditoria** (`llm_audit_logs`): uma linha por resposta servida, bloqueio de injection, tentativa de tier que falhou ou falha terminal.
  `totalRequests` conta tudo menos as tentativas de tier que falharam.
- **FinOps**: `finopsSavingsUsd` = custo que o Tier 0 de referência teria tido (tokens reais ou estimados em 4 chars/token) menos o custo real.
  Preços em `llm.router.pricing` (USD por 1M de tokens); modelo ausente = gratuito.
- **Alertas** (Discord) assíncronos, deduplicados por chave dentro de `llm.router.alerts.dedupe-seconds`, nunca derrubam a requisição
  (`llm.notification.failures`). Gatilhos: injection bloqueada, circuit breaker abrindo, custo diário > threshold e p95 > SLA
  (verificados a cada `check-interval-seconds` por `SlaMonitor`). A URL do webhook nunca é logada.
- **Schema**: Flyway (`V1__init.sql`, `V2__adopt_legacy_schema.sql`) + `ddl-auto: validate`. Bancos legados criados por `ddl-auto: update`
  (sem `flyway_schema_history`) são adotados por `baseline-on-migrate: true` com `baseline-version: 1`: a V1 é considerada aplicada e a V2
  (idempotente) acrescenta colunas, libera NULL em tier/provedor/modelo e garante os índices. Com `baseline-version: 0` a V1 rodaria e falharia
  com "table already exists". **Risco**: `baseline-on-migrate` baselina qualquer schema não vazio sem histórico; se o banco não for deste
  app, o `ddl-auto: validate` falha na subida (fail-fast) em vez de corromper dados. Faça backup antes de adotar um banco legado.
- **Health probes**: `/actuator/health/liveness` (só `livenessState`) e `/actuator/health/readiness` (`readinessState` + `db`; **sem Redis**,
  pois rate limit e cache são fail-open: com o Redis fora o serviço continua apto a receber tráfego). `/actuator/health` agregado cai (503)
  com o Redis DOWN e **não** deve ser usado como probe. **Requisito para o compose/Traefik e para o Deployment (4c)**: healthcheck/readinessProbe em
  `/actuator/health/readiness` e livenessProbe em `/actuator/health/liveness`.
- **Segurança**: logs sem prompt completo nem chaves (exceções logam só a classe); erros 500 sem detalhes; URLs de provedores só vêm da configuração.

## Rodando os testes

Sem Maven local, use Docker numa **cópia** do módulo (evita `target/` no repositório):

```bash
cp -r backend /tmp/backend-build
docker run --rm -m 1500m -v /tmp/backend-build:/w -v "$HOME/.m2":/root/.m2 -w /w \
  maven:3.9-eclipse-temurin-21 mvn -B -ntp verify
```

Os testes não usam rede nem Redis/Postgres reais (MockRestServiceServer, mocks do `StringRedisTemplate`, H2 com Flyway).
O relatório de cobertura JaCoCo fica em `target/site/jacoco`.

## Configuração

Veja `src/main/resources/application.yml` (chaves via variáveis de ambiente: `ANTHROPIC_API_KEY`, `GEMINI_API_KEY`, `GROQ_API_KEY`,
`OPENROUTER_API_KEY`, `LLM_ROUTER_TRUSTED_PROXIES`, `LLM_ROUTER_METRICS_WINDOW`, `LLM_LOCAL_ENABLED`, `LLM_LOCAL_BASE_URL`, `LANGSMITH_API_KEY`, `DISCORD_WEBHOOK_URL`). Nenhum segredo fica no código.
