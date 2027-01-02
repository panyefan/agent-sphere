package com.buukle.agent.device.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** Per-device policy for local tool availability and capability switches. Null values inherit desktop defaults. */
@Data
@TableName("agent_device_policy")
public class AgentDevicePolicy {

    @TableId(type = IdType.INPUT)
    private Long deviceId;
    private Long tenantId;
    private Boolean localToolsEnabled;
    private Boolean shellEnabled;
    private Boolean computerEnabled;
    private Boolean mediaEnabled;
    private Integer maxConcurrentJobs;
    private Long policyVersion;
    private String updatedBy;
    private LocalDateTime updatedAt;
}
