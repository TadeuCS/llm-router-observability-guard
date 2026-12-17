# Arquitetura

Visão geral e diagrama no [README](README.md). Decisões em [`docs/adr/`](docs/adr/).

- `backend/`: Controller -> RouterService (guard, rate limit, idempotência, tiers, auditoria).
- `dashboard/`: SPA consumindo apenas o contrato `backend/openapi.yaml`.
- Entrega: compose (local), GitLab CI/GitHub Actions, manifestos em `deploy/` via ArgoCD.
