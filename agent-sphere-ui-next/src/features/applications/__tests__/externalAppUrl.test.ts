import {
  belongsToExternalAppOrigin,
  buildExternalAppEntryUrl,
  chunkErrorBelongsToOrigin,
  EXTERNAL_APP_VERSION_PARAM,
  isChunkLoadError,
  isChunkLoadErrorText,
  nextExternalAppLoadToken,
  originOfUrl,
  resolveExternalAppUrl,
  withExternalAppCacheKey,
} from '../externalAppUrl';

describe('external app URL helpers', () => {
  it('resolves relative and absolute entry URLs', () => {
    expect(resolveExternalAppUrl('https://app.example.com/')).toBe(
      'https://app.example.com/',
    );
    expect(resolveExternalAppUrl('/apps/demo/')).toBe(
      `${window.location.origin}/apps/demo/`,
    );
    expect(resolveExternalAppUrl('')).toBe('');
  });

  it('adds a version parameter while preserving existing query and hash', () => {
    const url = withExternalAppCacheKey(
      'https://app.example.com/path?foo=1#/detail',
      'v2-token',
    );
    const parsed = new URL(url);
    expect(parsed.origin).toBe('https://app.example.com');
    expect(parsed.pathname).toBe('/path');
    expect(parsed.searchParams.get('foo')).toBe('1');
    expect(parsed.searchParams.get(EXTERNAL_APP_VERSION_PARAM)).toBe('v2-token');
    expect(parsed.hash).toBe('#/detail');
  });

  it('replaces an existing version parameter', () => {
    const url = withExternalAppCacheKey(
      'https://app.example.com/?_as_v=old',
      'new',
    );
    expect(new URL(url).searchParams.get(EXTERNAL_APP_VERSION_PARAM)).toBe(
      'new',
    );
  });

  it('builds a versioned entry URL from app metadata and load token', () => {
    const first = buildExternalAppEntryUrl(
      {
        entryUrl: 'https://app.example.com/app?tab=1',
        appVersion: '1.2.0',
        updatedAt: '2027-01-01T00:00:00',
      },
      'token-a',
    );
    const second = buildExternalAppEntryUrl(
      {
        entryUrl: 'https://app.example.com/app?tab=1',
        appVersion: '1.2.0',
        updatedAt: '2027-01-01T00:00:00',
      },
      'token-b',
    );
    const firstUrl = new URL(first);
    const secondUrl = new URL(second);
    expect(firstUrl.searchParams.get('tab')).toBe('1');
    expect(firstUrl.searchParams.get(EXTERNAL_APP_VERSION_PARAM)).toContain(
      '1.2.0-token-a',
    );
    expect(secondUrl.searchParams.get(EXTERNAL_APP_VERSION_PARAM)).toContain(
      '1.2.0-token-b',
    );
    expect(first).not.toBe(second);
  });

  it('uses updatedAt or a fallback version when appVersion is absent', () => {
    const updated = buildExternalAppEntryUrl(
      {
        entryUrl: 'https://app.example.com/',
        updatedAt: '2027-01-02T00:00:00',
      },
      't1',
    );
    expect(
      new URL(updated).searchParams.get(EXTERNAL_APP_VERSION_PARAM),
    ).toContain('2027-01-02T00:00:00-t1');
    const fallback = buildExternalAppEntryUrl(
      { entryUrl: 'https://app.example.com/' },
      't2',
    );
    expect(
      new URL(fallback).searchParams.get(EXTERNAL_APP_VERSION_PARAM),
    ).toBe('app-t2');
  });

  it('generates a new non-empty token for each call', () => {
    const first = nextExternalAppLoadToken();
    const second = nextExternalAppLoadToken();
    expect(first).toBeTruthy();
    expect(second).toBeTruthy();
    expect(first).not.toBe(second);
  });

  it('matches origins and detects chunk load errors', () => {
    const entry = 'https://app.example.com/index.html';
    expect(originOfUrl(entry)).toBe('https://app.example.com');
    expect(originOfUrl('not-a-url')).toBeNull();
    expect(
      belongsToExternalAppOrigin(
        'https://app.example.com/assets/chunk.js',
        entry,
      ),
    ).toBe(true);
    expect(
      belongsToExternalAppOrigin('https://other.example.com/chunk.js', entry),
    ).toBe(false);

    const chunkError = new Error(
      'Loading chunk 42 failed. (missing: https://app.example.com/42.js)',
    );
    expect(isChunkLoadError(chunkError)).toBe(true);
    expect(isChunkLoadErrorText('ChunkLoadError: boom')).toBe(true);
    expect(
      isChunkLoadErrorText(
        'Failed to fetch dynamically imported module: https://app.example.com/x.js',
      ),
    ).toBe(true);
    expect(isChunkLoadErrorText('TypeError: cannot read property')).toBe(false);
    expect(chunkErrorBelongsToOrigin(chunkError, entry)).toBe(true);
    expect(
      chunkErrorBelongsToOrigin(chunkError, 'https://other.example.com/'),
    ).toBe(false);
  });
});
