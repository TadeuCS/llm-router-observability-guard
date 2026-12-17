# Dashboard de observabilidade do LLM Router

SPA em React 18 + TypeScript estrito + Vite que consome **somente** o contrato HTTP do roteador
(`backend/openapi.yaml`, parte 4a). Quatro telas:

1. **Visão geral**: requisições, custo diário contra o limite, economia FinOps, p95 contra o SLA, injections bloqueadas e requisições por tier com estado do breaker.
2. **Latência por modelo**: p50/p95, requisições, erros, custo e economia, com seletor de janela (1h, 24h, 7d). Gráfico em SVG próprio (sem biblioteca) e tabela equivalente.
3. **Circuit breakers**: um cartão por tier, com badge de estado e destaque para `OPEN` e `FORCED_OPEN`. `failureRate = -1` (sem amostras) aparece como `n/d`.
4. **Guard**: últimos 20 eventos de prompt injection (regra, prévia sanitizada, trace).

Todas as telas têm estados de carregamento, erro (com "Tentar novamente") e vazio. O polling é configurável
(desligado, 5, 15, 30 ou 60 s), usa `AbortController` (cada ciclo aborta o anterior, então resposta atrasada
nunca sobrescreve a mais nova), pausa com a aba oculta e, se uma atualização falha, mantém os dados antigos com aviso.

## Como rodar

```bash
cd dashboard
npm install
npm run mock      # mock da API em http://127.0.0.1:8080 (somente loopback)
npm run dev       # http://127.0.0.1:5173, /api -> mock
```

Para apontar para o backend real: `API_TARGET=http://127.0.0.1:8080 npm run dev` (o padrão já é a porta 8080).

## Scripts

| Script | Função |
| --- | --- |
| `npm run build` | `tsc --noEmit` e build de produção |
| `npm run lint` | ESLint sem warnings |
| `npm test` / `npm run test:coverage` | Vitest (jsdom) com cobertura v8 |
| `npm run check:mobile` | Playwright/Chromium: `scrollWidth <= 390` nas 4 telas, claro e escuro (`BASE_URL`, `SHOTS_DIR`, `CHROMIUM_PATH` opcionais) |
| `npm run contract:update` | Substitui o snapshot de teste pelo `../backend/openapi.yaml` |

## Contrato

`src/test/openapi.snapshot.yaml` é uma **cópia** do contrato da Fase 4. Na integração com a 4a, rode
`npm run contract:update`. O teste `src/test/contract.test.ts` valida contra o snapshot, com um validador
próprio (`openapiSchema.ts`, usa a lib `yaml`): chaves `required`, tipos (inclusive `integer`), enums
(tiers e estados do breaker), `maxLength` do `promptPreview`, limites e default de `limit` e `window`,
para as fixtures e para cada resposta do mock. Os enums do cliente (`src/api/types.ts`) também são comparados ao snapshot.

Mutações manuais que o teste detectou (todas revertidas): tipo errado no mock (`p95LatencyMs` string),
estado de breaker fora do enum, campo obrigatório removido, enum alterado no snapshot e `promptPreview` com mais de 80 caracteres.

## Acessibilidade e tema

Tema claro/escuro (segue `prefers-color-scheme`, escolha salva em `localStorage`). `styles.test.ts` calcula o
contraste de todos os pares texto/fundo usados nos dois temas (>= 4,5:1; barras do gráfico >= 3:1).
Link "Pular para o conteúdo", foco visível, navegação por teclado, `aria-live` nas atualizações, barras de progresso
com `role="progressbar"`. Estados não dependem só de cor (o badge traz o texto). Abaixo de 640 px as tabelas viram cartões empilhados.

## Screenshots

`docs/`: `visao-geral`, `latencia`, `breakers` e `guard` em claro/escuro (1280 px) e `mobile-*` (390 px).

## Limitações e backlog

- O mock usa dados fixos; o comportamento real do backend (p50/p95, janelas) só será validado na integração com a 4a.
- Sem autenticação (o contrato não define). Não exponha o dashboard publicamente sem proxy autenticado.
- Nenhum teste e2e roda contra o backend real; `check:mobile` usa o mock.
- Opção Flutter fora do escopo (backlog).
- Tabelas empilhadas no mobile usam CSS `display` em elementos de tabela; leitores de tela podem perder a semântica de tabela nessa largura.
