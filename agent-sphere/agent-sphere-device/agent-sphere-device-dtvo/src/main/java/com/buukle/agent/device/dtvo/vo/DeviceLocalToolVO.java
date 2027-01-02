package com.buukle.agent.device.dtvo.vo;

import lombok.Data;

import java.io.Serializable;

/** Compact local tool summary exposed on a device. */
@Data
public class DeviceLocalToolVO implements Serializable {

    private Long id;
    private String name;
    private String displayName;
    private String version;
    private String risk;
    private boolean enabled;
    private boolean async;
}
