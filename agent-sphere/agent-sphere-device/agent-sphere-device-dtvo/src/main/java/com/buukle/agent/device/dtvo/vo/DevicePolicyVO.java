package com.buukle.agent.device.dtvo.vo;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Per-device local tool policy. Null switches inherit the desktop local defaults. */
@Data
public class DevicePolicyVO implements Serializable {

    private Long deviceId;
    private Boolean localToolsEnabled;
    private Boolean shellEnabled;
    private Boolean computerEnabled;
    private Boolean mediaEnabled;
    private Integer maxConcurrentJobs;
    private Long policyVersion;
    private String updatedBy;
    private LocalDateTime updatedAt;
}
