import { DesktopOutlined } from '@ant-design/icons';
import { useIntl } from '@umijs/max';
import { TagPill } from '@/components/ui/TagPill';
import type { DeviceSummary } from '@/services/agentSphere/deviceConnections';
import { DeviceConnectionItem } from './DeviceConnectionItem';
import { DevicePolicyPanel } from './DevicePolicyPanel';
import { DeviceToolAuthorizationPanel } from './DeviceToolAuthorizationPanel';
import { formatDeviceDateTime } from './localDevicesModel';

export interface LocalDeviceCardProps {
  device: DeviceSummary;
  isCurrent?: boolean;
  onAuthorizationUpdated?: () => void | Promise<unknown>;
  onPolicyUpdated?: () => void | Promise<unknown>;
}

export function LocalDeviceCard({
  device,
  isCurrent = false,
  onAuthorizationUpdated,
  onPolicyUpdated,
}: LocalDeviceCardProps) {
  const intl = useIntl();
  const connections = device.connections || [];
  const tools = device.tools || [];
  const localToolsReady =
    device.localToolsReady ?? (device.online && tools.length > 0);

  return (
    <section
      className={`local-devices-card local-devices-device-card${
        isCurrent ? ' is-current' : ''
      }`}
    >
      <div className="local-devices-device-head">
        <span className="local-devices-device-name">
          <DesktopOutlined />
          <span>{device.name}</span>
        </span>
        <span className="local-devices-device-tags">
          {isCurrent ? (
            <TagPill tone="blue">
              {intl.formatMessage({
                id: 'desktop.localDevices.device.currentTag',
              })}
            </TagPill>
          ) : null}
          <TagPill tone={device.online ? 'green' : 'amber'}>
            {intl.formatMessage({
              id: device.online
                ? 'desktop.status.deviceOnline'
                : 'desktop.status.deviceOffline',
            })}
          </TagPill>
          <TagPill tone={localToolsReady ? 'green' : 'amber'}>
            {intl.formatMessage({
              id: localToolsReady
                ? 'desktop.localDevices.device.localToolsReady'
                : 'desktop.localDevices.device.localToolsUnavailable',
            })}
          </TagPill>
        </span>
      </div>

      <div className="local-devices-fields">
        <div>
          <span className="local-devices-field-label">
            {intl.formatMessage({ id: 'desktop.status.os' })}
          </span>
          <span className="local-devices-field-value">
            {[device.os, device.arch].filter(Boolean).join(' / ') || '-'}
          </span>
        </div>
        <div>
          <span className="local-devices-field-label">
            {intl.formatMessage({
              id: 'desktop.localDevices.device.appVersion',
            })}
          </span>
          <span className="local-devices-field-value">
            {device.appVersion || '-'}
          </span>
        </div>
        <div>
          <span className="local-devices-field-label">
            {intl.formatMessage({
              id: 'desktop.localDevices.device.localRuntimeVersion',
            })}
          </span>
          <span className="local-devices-field-value">
            {device.localRuntimeVersion || '-'}
          </span>
        </div>
        <div>
          <span className="local-devices-field-label">
            {intl.formatMessage({ id: 'desktop.localDevices.device.lastSeen' })}
          </span>
          <span className="local-devices-field-value">
            {formatDeviceDateTime(device.lastSeenAt)}
          </span>
        </div>
      </div>

      <div className="local-devices-tools">
        <span className="local-devices-connections-title">
          {intl.formatMessage({ id: 'desktop.localDevices.device.localTools' })}
        </span>
        <div className="local-devices-tool-tags">
          {tools.length ? (
            tools.map((tool) => (
              <TagPill
                key={tool.name}
                tone={tool.enabled ? 'green' : 'default'}
              >
                {tool.displayName || tool.name}
              </TagPill>
            ))
          ) : (
            <span className="local-devices-connection-empty">
              {intl.formatMessage({
                id: 'desktop.localDevices.device.localToolsUnavailable',
              })}
            </span>
          )}
        </div>
      </div>

      <DevicePolicyPanel device={device} onUpdated={onPolicyUpdated} />

      <DeviceToolAuthorizationPanel
        device={device}
        onUpdated={onAuthorizationUpdated}
      />

      <div className="local-devices-connections">
        <span className="local-devices-connections-title">
          {intl.formatMessage({
            id: 'desktop.localDevices.device.connections',
          })}
        </span>
        {connections.length ? (
          connections.map((connection) => (
            <DeviceConnectionItem key={connection.id} connection={connection} />
          ))
        ) : (
          <span className="local-devices-connection-empty">
            {intl.formatMessage({ id: 'desktop.status.noConnections' })}
          </span>
        )}
      </div>
    </section>
  );
}
