import { getWebOrigin } from '@/utils/runtimeEnv';
import type { ApplicationVO } from './types';

export const EXTERNAL_APP_VERSION_PARAM = '_as_v';

const EXTERNAL_APP_FALLBACK_VERSION = 'app';
const CHUNK_LOAD_ERROR_PATTERNS = [
  /ChunkLoadError/i,
  /Loading (?:CSS )?chunk [\w.-]+ failed/i,
  /Failed to fetch dynamically imported module/i,
  /error loading dynamically imported module/i,
  /Importing a module script failed/i,
];

let externalAppLoadSequence = 0;

export function nextExternalAppLoadToken(): string {
  externalAppLoadSequence += 1;
  return `${Date.now().toString(36)}-${externalAppLoadSequence.toString(36)}`;
}

export function resolveExternalAppUrl(entryUrl?: string): string {
  if (!entryUrl) return '';
  if (/^https?:\/\//i.test(entryUrl)) return entryUrl;
  const base = getWebOrigin() || window.location.origin;
  try {
    return new URL(entryUrl, base).href;
  } catch {
    return entryUrl;
  }
}

export function originOfUrl(rawUrl?: string | null): string | null {
  if (!rawUrl) return null;
  try {
    return new URL(rawUrl).origin;
  } catch {
    return null;
  }
}

export function belongsToExternalAppOrigin(
  candidateUrl: string | null | undefined,
  entryUrl: string,
): boolean {
  const candidateOrigin = originOfUrl(candidateUrl);
  const entryOrigin = originOfUrl(entryUrl);
  return Boolean(
    candidateOrigin && entryOrigin && candidateOrigin === entryOrigin,
  );
}

export function withExternalAppCacheKey(url: string, key?: string): string {
  if (!url || !key) return url;
  try {
    const parsed = new URL(url);
    parsed.searchParams.set(EXTERNAL_APP_VERSION_PARAM, key);
    return parsed.toString();
  } catch {
    return url;
  }
}

export function buildExternalAppEntryUrl(
  app: Pick<ApplicationVO, 'entryUrl' | 'appVersion' | 'updatedAt'>,
  loadToken: string,
): string {
  const baseUrl = resolveExternalAppUrl(app.entryUrl);
  if (!baseUrl) return '';
  const version = (
    app.appVersion ||
    app.updatedAt ||
    EXTERNAL_APP_FALLBACK_VERSION
  ).trim();
  const key = loadToken ? `${version}-${loadToken}` : version;
  return withExternalAppCacheKey(baseUrl, key);
}

export function errorText(error: unknown): string {
  if (error == null) return '';
  if (typeof error === 'string') return error;
  if (error instanceof Error) {
    return [error.name, error.message, error.stack].filter(Boolean).join('\n');
  }
  if (typeof error === 'object') {
    const record = error as {
      name?: unknown;
      message?: unknown;
      stack?: unknown;
      reason?: unknown;
    };
    return [
      typeof record.name === 'string' ? record.name : '',
      typeof record.message === 'string' ? record.message : '',
      typeof record.stack === 'string' ? record.stack : '',
      record.reason != null && record.reason !== error
        ? errorText(record.reason)
        : '',
    ]
      .filter(Boolean)
      .join('\n');
  }
  try {
    return String(error);
  } catch {
    return '';
  }
}

export function isChunkLoadErrorText(value?: unknown): boolean {
  const text = typeof value === 'string' ? value : errorText(value);
  return CHUNK_LOAD_ERROR_PATTERNS.some((pattern) => pattern.test(text));
}

export function isChunkLoadError(error: unknown): boolean {
  return isChunkLoadErrorText(errorText(error));
}

export function chunkErrorBelongsToOrigin(
  error: unknown,
  entryUrl: string,
): boolean {
  const origin = originOfUrl(entryUrl);
  if (!origin) return false;
  return errorText(error).includes(origin);
}
