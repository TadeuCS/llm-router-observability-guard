# ADR-0004: Flyway no lugar de `ddl-auto: update`

- Status: aceito

## Contexto
`ddl-auto: update` altera o schema sem histórico nem revisão e é inseguro com várias réplicas.

## Decisão
Migrações versionadas com Flyway (`V1__init.sql`) e `ddl-auto: validate`.

## Consequências
Schema auditável e reproduzível; toda mudança de tabela exige nova migração.
