import { readFileSync } from 'node:fs';
import { parse } from 'yaml';

type Schema = {
  $ref?: string;
  type?: string;
  enum?: unknown[];
  required?: string[];
  properties?: Record<string, Schema>;
  additionalProperties?: Schema;
  items?: Schema;
  nullable?: boolean;
  maxLength?: number;
  minLength?: number;
};

type Response = { $ref?: string; content?: Record<string, { schema: Schema }> };

export const spec = parse(readFileSync('src/test/openapi.snapshot.yaml', 'utf8')) as {
  paths: Record<
    string,
    Record<string, { parameters?: { name: string; schema: Schema & { minimum?: number; maximum?: number; default?: unknown } }[]; responses?: Record<string, Response> }>
  >;
  components: { schemas: Record<string, Schema>; responses?: Record<string, Response> };
};

const kind = (v: unknown) => (Array.isArray(v) ? 'array' : v === null ? 'null' : typeof v);

function resolve(s: Schema): Schema {
  if (!s.$ref) return s;
  const name = s.$ref.replace('#/components/schemas/', '');
  const target = spec.components.schemas[name];
  if (!target) throw new Error(`schema ${name} nao existe no snapshot`);
  return target;
}

/** Valida `value` contra um schema do snapshot (tipos, enums, required, itens e mapas). Devolve as violacoes. */
export function validate(schema: string | Schema, value: unknown, path = typeof schema === 'string' ? schema : '$'): string[] {
  const s = resolve(typeof schema === 'string' ? { $ref: `#/components/schemas/${schema}` } : schema);
  if (value === null) return s.nullable ? [] : [`${path}: nulo nao permitido`];
  const errs: string[] = [];
  if (s.enum && !s.enum.includes(value)) errs.push(`${path}: valor ${JSON.stringify(value)} fora do enum`);
  if (s.type === 'integer') {
    if (!Number.isInteger(value)) errs.push(`${path}: esperado integer, veio ${kind(value)}`);
  } else if (s.type === 'object') {
    if (kind(value) !== 'object') return [`${path}: esperado object, veio ${kind(value)}`];
    const obj = value as Record<string, unknown>;
    for (const r of s.required ?? []) if (!(r in obj)) errs.push(`${path}.${r}: campo obrigatorio ausente`);
    for (const [k, p] of Object.entries(s.properties ?? {})) if (k in obj) errs.push(...validate(p, obj[k], `${path}.${k}`));
    if (s.additionalProperties) for (const [k, v] of Object.entries(obj)) if (!(k in (s.properties ?? {}))) errs.push(...validate(s.additionalProperties, v, `${path}.${k}`));
  } else if (s.type === 'array') {
    if (!Array.isArray(value)) return [`${path}: esperado array, veio ${kind(value)}`];
    value.forEach((it, i) => errs.push(...validate(s.items ?? {}, it, `${path}[${i}]`)));
  } else if (s.type && kind(value) !== s.type) errs.push(`${path}: esperado ${s.type}, veio ${kind(value)}`);
  if (typeof value === 'string') {
    if (s.maxLength !== undefined && value.length > s.maxLength) errs.push(`${path}: maior que maxLength ${s.maxLength}`);
    if (s.minLength !== undefined && value.length < s.minLength) errs.push(`${path}: menor que minLength ${s.minLength}`);
  }
  return errs;
}

/** Schema JSON da resposta `status` de `method path` (padrao GET), resolvido pelo CAMINHO do contrato (nao pelo nome do schema). */
export function responseSchema(path: string, status = '200', method: 'get' | 'post' = 'get'): Schema {
  let r = spec.paths[path]?.[method]?.responses?.[status];
  if (r?.$ref) r = spec.components.responses?.[r.$ref.replace('#/components/responses/', '')];
  const schema = r?.content?.['application/json']?.schema;
  if (!schema) throw new Error(`resposta ${status} de ${method.toUpperCase()} ${path} ausente no snapshot`);
  return schema;
}

export const enumOf = (schema: string): string[] => spec.components.schemas[schema]!.enum as string[];

/** Parametro de query declarado em `path` (GET). */
export function queryParam(path: string, name: string) {
  const p = spec.paths[path]?.get?.parameters?.find((x) => x.name === name);
  if (!p) throw new Error(`parametro ${name} ausente em ${path}`);
  return p.schema;
}
