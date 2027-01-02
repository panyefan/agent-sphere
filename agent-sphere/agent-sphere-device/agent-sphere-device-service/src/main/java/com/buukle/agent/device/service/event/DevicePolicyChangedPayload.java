package com.buukle.agent.device.service.event;

import java.io.Serializable;

/** Payload of {@code device_policy_changed}; null switches inherit desktop defaults. */
public record DevicePolicyChangedPayload(
        Long deviceId,
        Boolean localToolsEnabled,
        Boolean shellEnabled,
        Boolean computerEnabled,
        Boolean mediaEnabled,
        Integer maxConcurrentJobs,
        Long policyVersion
) implements Serializable {
}
