# Diretrizes

- Código, nomes e commits em en-US; documentação em pt-BR; descrições de teste em pt-BR.
- TDD: teste antes da implementação. Cobertura mínima de 90% no código novo.
- Commits pequenos, Conventional Commits. Sem segredos no repositório (gitleaks no CI).
- Mudança de arquitetura exige um ADR em `docs/adr/`.
- Infra: imagens com versão fixa, containers não-root, limites de memória, portas só em 127.0.0.1.
