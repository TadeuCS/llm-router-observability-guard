# ADR-0005: Deploy GitOps com ArgoCD

- Status: aceito

## Contexto
O deploy precisa ser auditável e reversível, sem credenciais do cluster no CI.

## Decisão
O CI constrói e publica a imagem e apenas atualiza a tag em `deploy/deployment.yaml` no repositório
GitOps. O ArgoCD detecta o commit e sincroniza o cluster (Rancher/OCI). Segredos ficam fora do git.

## Consequências
Rollback por `git revert`; o CI precisa de um token com escrita só no repo GitOps. Exige configurar
registry, repo e Secret antes do primeiro uso.
