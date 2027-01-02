import { useIntl } from '@umijs/max';
import { App as AntApp, Button, Switch } from 'antd';
import { useEffect, useState } from 'react';
import { deviceApi } from '@/services/agentSphere/devices';
import { toErrorMessage } from '@/services/http';
import type { DeviceSummary } from '@/services/agentSphere/deviceConnections';

export interface DevicePolicyPanelProps {
  device: DeviceSummary;
  onUpdated?: () => void | Promise<unknown>;
}

export function DevicePolicyPanel({
  device,
  onUpdated,
}: DevicePolicyPanelProps) {
  const intl = useIntl();
  const { message } = AntApp.useApp();
  const policy = device.policy;
  const [localToolsEnabled, setLocalToolsEnabled] = useState(
    policy?.localToolsEnabled ?? true,
  );
  const [shellEnabled, setShellEnabled] = useState(
    policy?.shellEnabled ?? true,
  );
  const [computerEnabled, setComputerEnabled] = useState(
    policy?.computerEnabled ?? true,
  );
  const [mediaEnabled, setMediaEnabled] = useState(
    policy?.mediaEnabled ?? true,
  );
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    setLocalToolsEnabled(device.policy?.localToolsEnabled ?? true);
    setShellEnabled(device.policy?.shellEnabled ?? true);
    setComputerEnabled(device.policy?.computerEnabled ?? true);
    setMediaEnabled(device.policy?.mediaEnabled ?? true);
  }, [device.policy]);

  const save = async () => {
    setSaving(true);
    try {
      await deviceApi.updatePolicy(device.id, {
        localToolsEnabled,
        shellEnabled,
        computerEnabled,
        mediaEnabled,
      });
      message.success(
        intl.formatMessage({ id: 'desktop.localDevices.policy.saved' }),
      );
      await onUpdated?.();
    } catch (error) {
      message.error(
        toErrorMessage(
          error,
          intl.formatMessage({ id: 'desktop.common.actionFailed' }),
        ),
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="desktop-device-policy">
      <div className="desktop-device-policy-head">
        <div>
          <div className="desktop-device-policy-title">
            {intl.formatMessage({ id: 'desktop.localDevices.policy.title' })}
          </div>
          <div className="desktop-device-policy-desc">
            {intl.formatMessage({
              id: 'desktop.localDevices.policy.description',
            })}
          </div>
        </div>
        <span className="desktop-device-policy-version">
          v{device.policy?.policyVersion ?? 0}
        </span>
      </div>
      <div className="desktop-device-policy-grid">
        <label>
          <Switch
            size="small"
            checked={localToolsEnabled}
            onChange={setLocalToolsEnabled}
          />
          <span>
            {intl.formatMessage({
              id: 'desktop.localDevices.policy.localToolsEnabled',
            })}
          </span>
        </label>
        <label>
          <Switch
            size="small"
            checked={shellEnabled}
            onChange={setShellEnabled}
          />
          <span>
            {intl.formatMessage({
              id: 'desktop.localDevices.policy.shellEnabled',
            })}
          </span>
        </label>
        <label>
          <Switch
            size="small"
            checked={computerEnabled}
            onChange={setComputerEnabled}
          />
          <span>
            {intl.formatMessage({
              id: 'desktop.localDevices.policy.computerEnabled',
            })}
          </span>
        </label>
        <label>
          <Switch
            size="small"
            checked={mediaEnabled}
            onChange={setMediaEnabled}
          />
          <span>
            {intl.formatMessage({
              id: 'desktop.localDevices.policy.mediaEnabled',
            })}
          </span>
        </label>
      </div>
      <div className="desktop-device-policy-actions">
        <Button
          size="small"
          type="primary"
          loading={saving}
          onClick={() => void save()}
        >
          {intl.formatMessage({ id: 'desktop.localDevices.policy.save' })}
        </Button>
      </div>
    </div>
  );
}
