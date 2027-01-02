import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { ApplicationVO } from '../types';

const mockLoadMicroApp = jest.fn();
const mockHistoryPush = jest.fn();

jest.mock('@umijs/max', () => ({
  getLocale: () => 'en-US',
  history: {
    push: (...args: unknown[]) => mockHistoryPush(...args),
  },
  useIntl: () => ({
    locale: 'en-US',
    formatMessage: ({ id }: { id: string }) => id,
  }),
}));

jest.mock('@ant-design/icons', () => new Proxy({}, { get: () => () => null }));

jest.mock('antd', () => {
  const React = require('react');
  const Button = ({
    children,
    onClick,
    icon,
    ...rest
  }: {
    children?: React.ReactNode;
    onClick?: () => void;
    icon?: React.ReactNode;
    [key: string]: unknown;
  }) =>
    React.createElement(
      'button',
      { ...rest, type: 'button', onClick },
      icon ?? null,
      children,
    );
  const Result = ({
    title,
    subTitle,
    extra,
  }: {
    title?: React.ReactNode;
    subTitle?: React.ReactNode;
    extra?: React.ReactNode;
  }) =>
    React.createElement(
      'div',
      { 'data-testid': 'external-app-result' },
      title,
      subTitle,
      extra,
    );
  const Spin = ({ children }: { children?: React.ReactNode }) =>
    React.createElement('div', null, children);
  const Space = ({ children }: { children?: React.ReactNode }) =>
    React.createElement('div', null, children);
  const Typography = {
    Text: ({ children }: { children?: React.ReactNode }) =>
      React.createElement('span', null, children),
  };
  return { Button, Result, Spin, Space, Typography };
});

jest.mock('qiankun', () => ({
  loadMicroApp: (...args: unknown[]) => mockLoadMicroApp(...args),
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({
    user: {
      id: 1,
      username: 'alice',
      displayName: 'Alice',
      currentTenantId: 2,
      token: 'token',
      permissions: ['apps.read'],
    },
  }),
}));

let hostModule: typeof import('../components/ExternalAppHost');

function createMicro(options?: { reject?: unknown }) {
  return {
    mountPromise: options?.reject
      ? Promise.reject(options.reject)
      : Promise.resolve(),
    unmount: jest.fn(async () => undefined),
  };
}

function makeApp(overrides: Partial<ApplicationVO> = {}): ApplicationVO {
  return {
    id: 1,
    appKey: 'demo-app',
    name: 'Demo App',
    entryMode: 'MICRO',
    entryUrl: 'https://app.example.com/',
    appVersion: '1.0.0',
    ...overrides,
  };
}

function entryVersion(callIndex: number): string | null {
  const call = mockLoadMicroApp.mock.calls[callIndex];
  const entry = String(call?.[0]?.entry ?? '');
  return new URL(entry).searchParams.get('_as_v');
}

beforeAll(() => {
  hostModule = require('../components/ExternalAppHost');
});

beforeEach(() => {
  mockLoadMicroApp.mockReset();
  mockHistoryPush.mockReset();
  mockLoadMicroApp.mockImplementation(() => createMicro());
});

describe('ExternalAppHost', () => {
  it('loads the micro app with a versioned entry URL and no-store entry fetch', async () => {
    const { ExternalAppHost } = hostModule;
    const fetchMock = jest.fn(async () => ({}));
    const originalFetch = window.fetch;
    window.fetch = fetchMock as unknown as typeof window.fetch;
    try {
      render(<ExternalAppHost app={makeApp()} />);
      await waitFor(() => expect(mockLoadMicroApp).toHaveBeenCalledTimes(1));
      const entry = String(mockLoadMicroApp.mock.calls[0][0].entry);
      const parsed = new URL(entry);
      expect(parsed.origin).toBe('https://app.example.com');
      expect(parsed.searchParams.get('_as_v')).toContain('1.0.0-');
      const config = mockLoadMicroApp.mock.calls[0][1];
      expect(typeof config.fetch).toBe('function');

      await config.fetch(entry);
      expect(fetchMock).toHaveBeenLastCalledWith(entry, {
        cache: 'no-store',
      });

      const assetUrl = 'https://app.example.com/chunk.js';
      await config.fetch(assetUrl, { credentials: 'include' });
      expect(fetchMock).toHaveBeenLastCalledWith(assetUrl, {
        credentials: 'include',
      });
    } finally {
      window.fetch = originalFetch;
    }
  });

  it('retries once with a new token after a chunk load failure', async () => {
    const { ExternalAppHost } = hostModule;
    render(<ExternalAppHost app={makeApp()} />);
    await waitFor(() => expect(mockLoadMicroApp).toHaveBeenCalledTimes(1));
    const firstEntry = entryVersion(0);

    await act(async () => {
      window.dispatchEvent(
        new ErrorEvent('error', {
          message:
            'Loading chunk 42 failed. (missing: https://app.example.com/42.js)',
          filename: 'https://app.example.com/app.js',
        }),
      );
    });

    await waitFor(() => expect(mockLoadMicroApp).toHaveBeenCalledTimes(2));
    expect(entryVersion(1)).not.toBe(firstEntry);
    expect(screen.queryByTestId('external-app-result')).toBeNull();

    await act(async () => {
      window.dispatchEvent(
        new ErrorEvent('error', {
          message:
            'Loading chunk 43 failed. (missing: https://app.example.com/43.js)',
          filename: 'https://app.example.com/app.js',
        }),
      );
    });

    await waitFor(() => {
      expect(screen.getByTestId('external-app-result')).toBeTruthy();
    });
    expect(mockLoadMicroApp).toHaveBeenCalledTimes(2);
  });

  it('reloads with a new token when the user clicks reload', async () => {
    const { ExternalAppHost } = hostModule;
    render(<ExternalAppHost app={makeApp()} />);
    await waitFor(() => expect(mockLoadMicroApp).toHaveBeenCalledTimes(1));
    const firstEntry = entryVersion(0);

    fireEvent.click(
      screen.getByRole('button', { name: /apps\.external\.reload/ }),
    );

    await waitFor(() => expect(mockLoadMicroApp).toHaveBeenCalledTimes(2));
    expect(entryVersion(1)).not.toBe(firstEntry);
  });

  it('retries a rejected entry load once', async () => {
    const { ExternalAppHost } = hostModule;
    mockLoadMicroApp
      .mockImplementationOnce(() =>
        createMicro({ reject: new Error('entry load failed') }),
      )
      .mockImplementationOnce(() => createMicro());

    render(<ExternalAppHost app={makeApp()} />);

    await waitFor(() => expect(mockLoadMicroApp).toHaveBeenCalledTimes(2));
    expect(screen.queryByTestId('external-app-result')).toBeNull();
  });
});
