package com.buukle.agent.device.dtvo.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

import java.io.Serializable;

/** Update a device's local tool policy. Null fields keep their current value. */
@Data
public class UpdateDevicePolicyDTO implements Serializable {

    private Boolean localToolsEnabled;
    private Boolean shellEnabled;
    private Boolean computerEnabled;
    private Boolean mediaEnabled;
    @Min(1)
    @Max(8)
    private Integer maxConcurrentJobs;
}
