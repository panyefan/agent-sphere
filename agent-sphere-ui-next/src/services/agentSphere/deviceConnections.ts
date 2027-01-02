import { API_PATHS } from '@/constants/endpoints';
import { request } from '../http';

export interface DeviceConnection {
  id: number;
  deviceId: number;
  deviceName?: string;
  name: string;
  connectionKind: 'OPENCODE' | 'CODEX';
  status: string;
  online: boolean;
  appVersion?: string;
  runtimeVersion?: string;
  driverState?: string;
  driverVersion?: string;
  driverMessage?: string;
  driverReady?: boolean;
  os?: string;
  arch?: string;
  tokenPrefix?: string;
  lastSeenAt?: string;
  createdAt?: string;
}

export interface DevicePolicy {
  deviceId: number;
  localToolsEnabled?: boolean | null;
  shellEnabled?: boolean | null;
  computerEnabled?: boolean | null;
  mediaEnabled?: boolean | null;
  maxConcurrentJobs?: number | null;
  policyVersion?: number;
  updatedBy?: string;
  updatedAt?: string;
}

export interface DeviceLocalTool {
  id?: number;
  name: string;
  displayName?: string;
  version?: string;
  risk?: string;
  enabled: boolean;
  async?: boolean;
}

export interface DeviceSummary {
  id: number;
  name: string;
  os?: string;
  arch?: string;
  appVersion?: string;
  status: string;
  online: boolean;
  localToolsReady?: boolean | null;
  localRuntimeVersion?: string;
  localToolsSyncAt?: string;
  toolAuthorization: string;
  lastSeenAt?: string;
  createdAt?: string;
  policy?: DevicePolicy;
  tools?: DeviceLocalTool[];
  connections: DeviceConnection[];
}

export interface IssuedDeviceConnectionToken {
  id: number;
  deviceId: number;
  name: string;
  connectionKind: string;
  token: string;
  tokenPrefix: string;
}

export const deviceConnectionApi = {
  list: () => request<DeviceConnection[]>(API_PATHS.DEVICES),
  summary: () => request<DeviceSummary[]>(API_PATHS.DEVICES_SUMMARY),
  create: (data: {
    name: string;
    connectionKind: 'OPENCODE' | 'CODEX';
    deviceKey?: string;
    os?: string;
    arch?: string;
  }) =>
    request<IssuedDeviceConnectionToken>(API_PATHS.DEVICES, {
      method: 'POST',
      data,
    }),
  delete: (id: number) =>
    request<void>(API_PATHS.DEVICE_DETAIL(id), { method: 'DELETE' }),
};
