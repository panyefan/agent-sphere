package com.buukle.agent.device.dtvo.vo;

import com.buukle.agent.device.dtvo.enums.DeviceToolAuthorization;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Device summary: machine presence plus its independent runtime connections. */
@Data
public class DeviceVO implements Serializable {

    private Long id;
    private String name;
    private String os;
    private String arch;
    private String appVersion;
    private String status;
    private boolean online;
    private Boolean localToolsReady;
    private String localRuntimeVersion;
    private LocalDateTime localToolsSyncAt;
    private DeviceToolAuthorization toolAuthorization;
    private LocalDateTime lastSeenAt;
    private LocalDateTime createdAt;
    private DevicePolicyVO policy;
    private List<DeviceLocalToolVO> tools = new ArrayList<>();
    private List<DeviceConnectionVO> connections = new ArrayList<>();
}
