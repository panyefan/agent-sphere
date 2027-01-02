package com.buukle.agent.instance.dtvo.dto;

import lombok.Data;

import java.io.Serializable;

/** Select the desktop device that should execute local tools for a session. */
@Data
public class UpdateSessionDeviceDTO implements Serializable {
    /** Primary target device (machine). */
    private Long deviceId;
    /** Optional runtime connection for OPENCODE/CODEX background tasks. */
    private Long runtimeConnectionId;
    /** Legacy connection binding; maps to deviceId/runtimeConnectionId server-side. */
    private Long deviceConnectionId;
}
