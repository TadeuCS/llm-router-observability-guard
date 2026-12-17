-- Idempotente: em bancos novos (V1 acabou de rodar) nao faz nada; em bancos legados criados por ddl-auto update
-- (baseline na V1) acrescenta o que o schema antigo nao tinha.
ALTER TABLE llm_audit_logs ADD COLUMN IF NOT EXISTS task_type VARCHAR(32);
ALTER TABLE llm_audit_logs ADD COLUMN IF NOT EXISTS rule_triggered VARCHAR(64);
ALTER TABLE llm_audit_logs ADD COLUMN IF NOT EXISTS prompt_preview VARCHAR(80);
ALTER TABLE llm_audit_logs ADD COLUMN IF NOT EXISTS error_class VARCHAR(64);

-- Tentativas falhas e bloqueios nao tem tier/provedor/modelo.
ALTER TABLE llm_audit_logs ALTER COLUMN tier_used DROP NOT NULL;
ALTER TABLE llm_audit_logs ALTER COLUMN provider DROP NOT NULL;
ALTER TABLE llm_audit_logs ALTER COLUMN model DROP NOT NULL;

CREATE INDEX IF NOT EXISTS idx_audit_created_at ON llm_audit_logs (created_at);
CREATE INDEX IF NOT EXISTS idx_audit_blocked_created ON llm_audit_logs (blocked_prompt_injection, created_at DESC);
