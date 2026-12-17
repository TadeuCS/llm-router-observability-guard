# ADR-0001: Roteamento por tiers e fallback

- Status: aceito

## Contexto
Provedores diferem em custo, latência e disponibilidade; muitas tarefas não precisam do modelo mais caro.

## Decisão
Quatro tiers (0 complexo pago, 1 rápido gratuito, 2 código gratuito, 3 local). O `taskType` define a
ordem (ver matriz no README); `preferredTier` vem primeiro. Falha retentável (429/5xx/timeout/circuit
aberto) avança ao próximo tier; tier sem chave é pulado como DISABLED.

## Consequências
Reduz custo (economia FinOps medida contra o Tier 0) e melhora disponibilidade. Latência pode somar
tentativas; qualidade varia por tier.
