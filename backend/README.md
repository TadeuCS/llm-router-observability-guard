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
- **Rate limit**: janela deslizante em ZSET do Redis por `X-Client-Id` (ou IP). **Fail-open**: se o Redis cair, a requisição passa,
  com log e métrica `llm.ratelimit.failopen` (disponibilidade do roteador vale mais que throttling estrito). O check-then-add não é
  atômico: rajadas concorrentes podem exceder o limite em poucas requisições (aceitável para proteção contra abuso).
  `X-Client-Id` é informado pelo cliente (falsificável); em produção, aplique o limite real no proxy.
- O rate limit roda **antes** do guard: prompts bloqueados também consomem cota.
- **Idempotência**: chave = hash de cliente + (`Idempotency-Key` ou prompt + taskType), TTL `idempotency-ttl-seconds`. Também fail-open
  (`llm.cache.failopen`). Respostas repetidas não geram nova linha de auditoria.
- **Percentis**: nearest-rank (posto = ceil(p·n)), calculados no banco buscando só a linha do posto (página de tamanho 1);
  nada é carregado em memória. O `p95LatencyMs` do resumo considera todo o histórico de respostas servidas.
- **Auditoria** (`llm_audit_logs`): uma linha por resposta servida, bloqueio de injection, tentativa de tier que falhou ou falha terminal.
  `totalRequests` conta tudo menos as tentativas de tier que falharam.
- **FinOps**: `finopsSavingsUsd` = custo que o Tier 0 de referência teria tido (tokens reais ou estimados em 4 chars/token) menos o custo real.
  Preços em `llm.router.pricing` (USD por 1M de tokens); modelo ausente = gratuito.
- **Alertas** (Discord) assíncronos, deduplicados por chave dentro de `llm.router.alerts.dedupe-seconds`, nunca derrubam a requisição
  (`llm.notification.failures`). Gatilhos: injection bloqueada, circuit breaker abrindo, custo diário > threshold e p95 > SLA
  (verificados a cada `check-interval-seconds` por `SlaMonitor`). A URL do webhook nunca é logada.
- **Schema**: Flyway (`V1__init.sql`) + `ddl-auto: validate`. Bancos que já tinham a tabela criada por `ddl-auto: update` precisam ser recriados ou baselinados.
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
`OPENROUTER_API_KEY`, `LLM_LOCAL_ENABLED`, `LLM_LOCAL_BASE_URL`, `LANGSMITH_API_KEY`, `DISCORD_WEBHOOK_URL`). Nenhum segredo fica no código.
