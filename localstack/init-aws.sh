#!/usr/bin/env bash
set -euo pipefail

echo "Bootstrapping LocalStack SSM parameters and Secrets Manager secrets..."

awslocal ssm put-parameter \
  --name "/llm-router/config/daily-cost-threshold-usd" \
  --value "5.00" \
  --type "String" \
  --overwrite

awslocal ssm put-parameter \
  --name "/llm-router/config/p95-latency-sla-ms" \
  --value "2500" \
  --type "String" \
  --overwrite

awslocal secretsmanager create-secret \
  --name "llm-router/provider-keys" \
  --secret-string '{"anthropic":"placeholder","gemini":"placeholder","groq":"placeholder","openrouter":"placeholder"}' \
  || awslocal secretsmanager put-secret-value \
  --secret-id "llm-router/provider-keys" \
  --secret-string '{"anthropic":"placeholder","gemini":"placeholder","groq":"placeholder","openrouter":"placeholder"}'

echo "LocalStack bootstrap completed."
