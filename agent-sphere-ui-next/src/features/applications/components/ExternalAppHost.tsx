import {
  ArrowLeftOutlined,
  ExportOutlined,
  ReloadOutlined,
} from '@ant-design/icons';
import { getLocale, history, useIntl } from '@umijs/max';
import { Button, Result, Space, Spin, Typography } from 'antd';
import { loadMicroApp } from 'qiankun';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { APPLICATION_ENTRY_MODE } from '@/constants/status';
import { TIMING } from '@/constants/timing';
import { useAuth } from '@/contexts/AuthContext';
import type { ApplicationVO } from '@/features/applications/types';
import { getApiOrigin, getWebOrigin } from '@/utils/runtimeEnv';
import {
  belongsToExternalAppOrigin,
  buildExternalAppEntryUrl,
  chunkErrorBelongsToOrigin,
  errorText,
  isChunkLoadErrorText,
  nextExternalAppLoadToken,
  resolveExternalAppUrl,
} from '../externalAppUrl';

function parseAppConfig(config?: string): Record<string, unknown> {
  if (!config) return {};
  try {
    const parsed = JSON.parse(config);
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed)
      ? (parsed as Record<string, unknown>)
      : {};
  } catch {
    return {};
  }
}

function resolvePublicPath(app: ApplicationVO): string {
  if (app.activeRule) {
    return app.activeRule.endsWith('/') ? app.activeRule : `${app.activeRule}/`;
  }
  if (app.entryUrl) {
    try {
      const path = new URL(resolveExternalAppUrl(app.entryUrl)).pathname;
      if (path.endsWith('/')) return path;
      const last = path.split('/').pop() ?? '';
      return last.includes('.')
        ? path.slice(0, path.length - last.length)
        : `${path}/`;
    } catch {
      // Fall through to the app key convention.
    }
  }
  return `/apps/${app.appKey}/`;
}

export function ExternalAppHost({ app }: { app: ApplicationVO }) {
  const intl = useIntl();
  const { user } = useAuth();
  const containerRef = useRef<HTMLDivElement>(null);
  const microRef = useRef<ReturnType<typeof loadMicroApp> | null>(null);
  const appRef = useRef(app);
  const userRef = useRef(user);
  const permissionsRef = useRef(new Set<string>());
  const lastAutoRetryAtRef = useRef(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(false);
  const [reloadVersion, setReloadVersion] = useState(0);
  const [mountToken] = useState(nextExternalAppLoadToken);

  appRef.current = app;
  userRef.current = user;
  permissionsRef.current = new Set(user?.permissions ?? []);

  const baseEntryUrl = useMemo(
    () => resolveExternalAppUrl(app.entryUrl),
    [app.entryUrl],
  );
  const entryUrl = useMemo(
    () =>
      buildExternalAppEntryUrl(
        {
          entryUrl: app.entryUrl,
          appVersion: app.appVersion,
          updatedAt: app.updatedAt,
        },
        `${mountToken}-${reloadVersion}`,
      ),
    [
      app.entryUrl,
      app.appVersion,
      app.updatedAt,
      mountToken,
      reloadVersion,
    ],
  );
  const configSnapshot = [
    app.appKey,
    app.entryMode ?? '',
    app.entryUrl ?? '',
    app.activeRule ?? '',
    app.name ?? '',
    app.nameKey ?? '',
    app.config ?? '',
    app.appVersion ?? '',
    app.updatedAt ?? '',
  ].join('\u0001');

  useEffect(() => {
    lastAutoRetryAtRef.current = 0;
  }, [configSnapshot]);

  const reloadApp = useCallback(() => {
    lastAutoRetryAtRef.current = 0;
    setLoading(true);
    setError(false);
    setReloadVersion((version) => version + 1);
  }, []);

  useEffect(() => {
    const currentApp = appRef.current;
    if (
      currentApp.entryMode === APPLICATION_ENTRY_MODE.IFRAME ||
      currentApp.entryMode === APPLICATION_ENTRY_MODE.NEW_TAB
    ) {
      setLoading(false);
      setError(false);
      return;
    }
    const container = containerRef.current;
    if (!container || !currentApp.entryUrl) {
      setError(true);
      setLoading(false);
      return;
    }

    let disposed = false;
    let retryTriggered = false;
    setLoading(true);
    setError(false);

    const activeEntryUrl = entryUrl;
    const activeBaseEntryUrl = baseEntryUrl;

    const tryAutoRetry = () => {
      const now = Date.now();
      if (
        lastAutoRetryAtRef.current > 0 &&
        now - lastAutoRetryAtRef.current <
          TIMING.EXTERNAL_APP_AUTO_RETRY_COOLDOWN_MS
      ) {
        return false;
      }
      lastAutoRetryAtRef.current = now;
      setLoading(true);
      setError(false);
      setReloadVersion((version) => version + 1);
      return true;
    };

    const handleLoadFailure = (reason?: unknown) => {
      if (disposed) return;
      if (!retryTriggered && tryAutoRetry()) {
        retryTriggered = true;
        return;
      }
      if (retryTriggered) return;
      setError(true);
      setLoading(false);
    };

    const handleWindowError = (event: Event) => {
      if (disposed) return;
      const target = event.target;
      if (
        target instanceof HTMLScriptElement ||
        target instanceof HTMLLinkElement
      ) {
        const resourceUrl =
          target instanceof HTMLScriptElement ? target.src : target.href;
        if (belongsToExternalAppOrigin(resourceUrl, activeBaseEntryUrl)) {
          handleLoadFailure(
            new Error(`External app resource failed: ${resourceUrl}`),
          );
        }
        return;
      }
      const errorEvent = event as ErrorEvent;
      const detail = [
        errorEvent.message,
        errorEvent.filename,
        errorText(errorEvent.error),
      ]
        .filter(Boolean)
        .join('\n');
      if (
        isChunkLoadErrorText(detail) &&
        chunkErrorBelongsToOrigin(detail, activeBaseEntryUrl)
      ) {
        handleLoadFailure(errorEvent.error ?? new Error(detail));
      }
    };

    const handleUnhandledRejection = (event: PromiseRejectionEvent) => {
      if (disposed) return;
      const detail = errorText(event.reason);
      if (
        isChunkLoadErrorText(detail) &&
        chunkErrorBelongsToOrigin(detail, activeBaseEntryUrl)
      ) {
        handleLoadFailure(event.reason);
      }
    };

    window.addEventListener('error', handleWindowError, true);
    window.addEventListener('unhandledrejection', handleUnhandledRejection);

    try {
      const appConfig = parseAppConfig(currentApp.config);
      const asBase = getApiOrigin() || getWebOrigin();
      if (asBase && !appConfig.asBaseUrl) {
        appConfig.asBaseUrl = asBase;
      }
      const entryFetch: typeof window.fetch = (input, init) => {
        const requestUrl =
          typeof input === 'string'
            ? input
            : input instanceof URL
              ? input.href
              : input.url;
        if (requestUrl === activeEntryUrl) {
          return window.fetch(input, { ...(init ?? {}), cache: 'no-store' });
        }
        return window.fetch(input, init);
      };
      const micro = loadMicroApp(
        {
          name: currentApp.appKey,
          entry: activeEntryUrl,
          container,
          props: {
            basename: currentApp.activeRule || `/apps/${currentApp.appKey}`,
            publicPath: resolvePublicPath(currentApp),
            appName: currentApp.name || currentApp.appKey,
            appConfig,
            getToken: () => userRef.current?.token ?? '',
            getUser: () => ({
              id: userRef.current?.id ?? 0,
              name:
                userRef.current?.displayName ||
                userRef.current?.username ||
                '',
              tenantId: userRef.current?.currentTenantId ?? 0,
            }),
            getLocale: () => getLocale() as 'zh-CN' | 'en-US',
            navigate: (path: string) => history.push(path),
            hasPermission: (code: string) => permissionsRef.current.has(code),
            onContextChange: () => {},
            theme: {},
          },
        },
        { fetch: entryFetch },
      );
      microRef.current = micro;
      micro.mountPromise
        .then(() => {
          if (!disposed) setLoading(false);
        })
        .catch((reason) => {
          handleLoadFailure(reason);
        });
    } catch (reason) {
      handleLoadFailure(reason);
    }

    return () => {
      disposed = true;
      window.removeEventListener('error', handleWindowError, true);
      window.removeEventListener(
        'unhandledrejection',
        handleUnhandledRejection,
      );
      microRef.current?.unmount().catch(() => {
        // The host is already gone.
      });
      microRef.current = null;
    };
  }, [baseEntryUrl, configSnapshot, entryUrl]);

  const openExternal = () => {
    if (entryUrl) window.open(entryUrl, '_blank', 'noopener');
  };

  const showReload =
    Boolean(entryUrl) && app.entryMode !== APPLICATION_ENTRY_MODE.NEW_TAB;

  const header = (
    <div className="app-host-head">
      <Button
        icon={<ArrowLeftOutlined />}
        onClick={() => history.push('/apps')}
      >
        {intl.formatMessage({ id: 'apps.backToApps' })}
      </Button>
      <Typography.Text strong>
        {app.name || app.nameKey || app.appKey}
      </Typography.Text>
      {app.appVersion ? (
        <Typography.Text type="secondary">{app.appVersion}</Typography.Text>
      ) : null}
      <span className="app-host-spacer" />
      {showReload ? (
        <Button
          type="link"
          icon={<ReloadOutlined />}
          onClick={reloadApp}
        >
          {intl.formatMessage({ id: 'apps.external.reload' })}
        </Button>
      ) : null}
      {entryUrl ? (
        <Button type="link" icon={<ExportOutlined />} onClick={openExternal}>
          {intl.formatMessage({ id: 'apps.external.openNewWindow' })}
        </Button>
      ) : null}
    </div>
  );

  if (app.entryMode === APPLICATION_ENTRY_MODE.NEW_TAB) {
    return (
      <div className="app-host">
        {header}
        <Result
          className="app-host-result"
          status="info"
          title={app.name || app.nameKey || app.appKey}
          subTitle={intl.formatMessage({ id: 'apps.external.openHint' })}
          extra={
            entryUrl ? (
              <Button type="primary" onClick={openExternal}>
                {intl.formatMessage({ id: 'apps.external.open' })}
              </Button>
            ) : null
          }
        />
      </div>
    );
  }

  return (
    <div className="app-host">
      {header}
      {error ? (
        <Result
          className="app-host-result"
          status="warning"
          title={intl.formatMessage({ id: 'apps.external.loadFailed' })}
          subTitle={intl.formatMessage({ id: 'apps.external.loadFailedDesc' })}
          extra={
            entryUrl ? (
              <Space>
                {showReload ? (
                  <Button icon={<ReloadOutlined />} onClick={reloadApp}>
                    {intl.formatMessage({ id: 'apps.external.reload' })}
                  </Button>
                ) : null}
                <Button type="primary" onClick={openExternal}>
                  {intl.formatMessage({ id: 'apps.external.openNewWindow' })}
                </Button>
              </Space>
            ) : null
          }
        />
      ) : null}
      {app.entryMode === APPLICATION_ENTRY_MODE.IFRAME ? (
        entryUrl ? (
          <iframe
            key={entryUrl}
            className="app-host-frame"
            title={app.name || app.appKey}
            src={entryUrl}
            sandbox="allow-scripts allow-forms allow-popups allow-downloads allow-same-origin"
            onError={() => setError(true)}
          />
        ) : null
      ) : (
        <Spin spinning={loading}>
          <div className="app-host-micro" ref={containerRef} />
        </Spin>
      )}
    </div>
  );
}
