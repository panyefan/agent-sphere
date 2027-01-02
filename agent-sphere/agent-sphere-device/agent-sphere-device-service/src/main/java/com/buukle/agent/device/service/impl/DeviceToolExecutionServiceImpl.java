package com.buukle.agent.device.service.impl;

import com.buukle.agent.capability.builtin.tool.device.dtvo.LocalToolCallDTO;
import com.buukle.agent.capability.builtin.tool.device.dtvo.LocalToolCallbackDTO;
import com.buukle.agent.capability.builtin.tool.device.dtvo.LocalToolConstants;
import com.buukle.agent.capability.builtin.tool.device.dtvo.LocalToolExecutionRequest;
import com.buukle.agent.capability.builtin.tool.device.dtvo.LocalToolResultPayload;
import com.buukle.agent.capability.builtin.tool.device.dtvo.LocalToolVO;
import com.buukle.agent.capability.builtin.tool.device.spi.LocalToolCatalogSpi;
import com.buukle.agent.common.constant.BackgroundJobConstants;
import com.buukle.agent.capability.builtin.tool.device.spi.LocalToolExecutionSpi;
import com.buukle.agent.device.domain.AgentDevice;
import com.buukle.agent.device.domain.AgentDeviceConnection;
import com.buukle.agent.device.domain.AgentDevicePolicy;
import com.buukle.agent.device.domain.AgentDeviceToolRun;
import com.buukle.agent.device.dtvo.DevicePresence;
import com.buukle.agent.device.dtvo.enums.DeviceConnectionStatus;
import com.buukle.agent.device.repository.AgentDeviceConnectionMapper;
import com.buukle.agent.device.repository.AgentDeviceMapper;
import com.buukle.agent.device.repository.AgentDevicePolicyMapper;
import com.buukle.agent.device.service.DeviceConnectionStreamService;
import com.buukle.agent.device.service.DeviceToolRunService;
import com.buukle.agent.device.service.event.DeviceConnectionStreamEvent;
import org.springframework.beans.factory.annotation.Autowired;
import com.buukle.agent.instance.dtvo.dto.BackgroundJobResult;
import com.buukle.agent.instance.dtvo.dto.BackgroundJobStartCommand;
import com.buukle.agent.instance.dtvo.enums.BackgroundJobChannel;
import com.buukle.agent.instance.dtvo.enums.BackgroundJobStatus;
import com.buukle.agent.instance.dtvo.vo.BackgroundJobVO;
import com.buukle.agent.instance.dtvo.vo.SyncWaitOutcome;
import com.buukle.agent.instance.spi.BackgroundJobSpi;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceToolExecutionServiceImpl implements LocalToolExecutionSpi {

    private static final ObjectMapper JSON = new ObjectMapper();
    /** Grace beyond the executor timeout so a timeout-to-background promotion callback settles first. */
    private static final long SYNC_RESULT_GRACE_MS = 5_000L;

    private final LocalToolCatalogSpi catalogSpi;
    private final DeviceToolRunService runService;
    private final AgentDeviceConnectionMapper connectionMapper;
    private final DeviceConnectionStreamService streamService;
    private final BackgroundJobSpi backgroundJobSpi;

    /** Optional in unit slices: resolves device presence and per-device policy. */
    @Autowired(required = false)
    private AgentDeviceMapper deviceMapper;

    @Autowired(required = false)
    private AgentDevicePolicyMapper policyMapper;

    @Override
    public String execute(LocalToolExecutionRequest request) {
        if (request == null) {
            return error("local_tool_invalid", "local tool binding is incomplete");
        }
        String toolKey = request.getToolKey();
        if (toolKey == null || toolKey.isBlank()) {
            toolKey = request.getToolName();
        }
        String arguments = request.getArgumentsJson() == null || request.getArgumentsJson().isBlank()
                ? "{}" : request.getArgumentsJson();

        Long targetDeviceId = request.getDeviceId();
        AgentDeviceConnection connection = request.getConnectionId() == null
                ? null : connectionMapper.selectById(request.getConnectionId());
        if (connection != null && targetDeviceId == null) {
            targetDeviceId = connection.getDeviceId();
        }
        if (request.getConnectionId() != null) {
            String earlyConnectionError = localConnectionError(connection);
            if (earlyConnectionError != null) {
                return failWithRecord(request, request.getConnectionId(), targetDeviceId,
                        request.getToolId(), arguments, LocalToolConstants.ERROR_CONNECTION_OFFLINE,
                        earlyConnectionError);
            }
        }

        LocalToolVO tool = resolveTool(request, toolKey, targetDeviceId);
        if (tool == null && request.getToolId() != null && request.getToolId() > 0) {
            // Legacy binding by a concrete device tool id.
            tool = catalogSpi.getTool(request.getToolId());
        }
        if (tool != null) {
            if (targetDeviceId == null && tool.getDeviceId() != null) {
                targetDeviceId = tool.getDeviceId();
            }
            if (connection == null && tool.getConnectionId() != null) {
                connection = connectionMapper.selectById(tool.getConnectionId());
            }
            if (targetDeviceId == null && connection != null) {
                targetDeviceId = connection.getDeviceId();
            }
        }
        if (targetDeviceId == null && request.getConnectionId() != null && connection == null) {
            targetDeviceId = null;
        }
        Long toolId = tool == null ? request.getToolId() : tool.getId();
        Long connectionId = connection == null ? null : connection.getId();
        if (connectionId == null && tool != null) {
            connectionId = tool.getConnectionId();
        }

        if (targetDeviceId == null && connectionId == null) {
            return failWithRecord(request, connectionId, null, toolId, arguments,
                    LocalToolConstants.ERROR_DEVICE_NOT_SELECTED,
                    "no target device selected for local tool execution");
        }
        if (tool == null || !tool.isEnabled()) {
            return failWithRecord(request, connectionId, targetDeviceId, toolId, arguments,
                    "local_tool_unavailable",
                    "the selected device has not registered this local tool");
        }
        if (connection == null) {
            return failWithRecord(request, null, targetDeviceId, toolId, arguments,
                    LocalToolConstants.ERROR_CONNECTION_NOT_BOUND,
                    "local tool has no device connection");
        }

        String connectionError = localConnectionError(connection);
        if (connectionError != null) {
            return failWithRecord(request, connectionId, targetDeviceId, toolId, arguments,
                    LocalToolConstants.ERROR_CONNECTION_OFFLINE, connectionError);
        }

        if (deviceMapper != null && targetDeviceId != null) {
            AgentDevice device = deviceMapper.selectById(targetDeviceId);
            if (device == null) {
                return failWithRecord(request, connectionId, targetDeviceId, toolId, arguments,
                        "device_not_found", "target device does not exist");
            }
            if (!DevicePresence.online(device.getStatus(), device.getLastSeenAt(), LocalDateTime.now())) {
                return failWithRecord(request, connectionId, targetDeviceId, toolId, arguments,
                        LocalToolConstants.ERROR_DEVICE_OFFLINE,
                        "target device is offline; open AgentSphere Desktop and retry");
            }
            if (Boolean.FALSE.equals(device.getLocalToolsReady())) {
                return failWithRecord(request, connectionId, targetDeviceId, toolId, arguments,
                        LocalToolConstants.ERROR_LOCAL_RUNTIME_UNAVAILABLE,
                        "local tool runtime is not ready on the target device");
            }
        }

        String policyError = policyError(targetDeviceId, tool.getName());
        if (policyError != null) {
            return failWithRecord(request, connectionId, targetDeviceId, toolId, arguments,
                    LocalToolConstants.ERROR_LOCAL_TOOL_DISABLED, policyError);
        }

        // Driver readiness (OPENCODE/CODEX) is intentionally not checked here:
        // local tools run through the desktop runtime stream, not the coding driver.
        AgentDeviceToolRun run = runService.create(connectionId, targetDeviceId,
                tool.getId(), request.getSessionId(), request.getRunId(), request.getCallId(), arguments);

        String commandId = UUID.randomUUID().toString();
        int timeoutSec = timeoutSeconds(tool);
        LocalToolCallDTO command = new LocalToolCallDTO();
        command.setCommandId(commandId);
        command.setRunId(run.getId());
        command.setAgentRunId(request.getRunId());
        command.setSessionId(request.getSessionId());
        command.setCallId(request.getCallId());
        command.setConnectionId(connectionId);
        command.setToolName(tool.getName());
        command.setArgumentsJson(arguments);
        command.setTimeoutSec(timeoutSec);
        command.setAsync(tool.isAsync());

        String displayName = tool.getDisplayName() != null && !tool.getDisplayName().isBlank()
                ? tool.getDisplayName() : tool.getName();
        boolean asyncTool = tool.isAsync();
        String deliveryMode = asyncTool
                ? BackgroundJobConstants.DELIVERY_MODE_BACKGROUND
                : BackgroundJobConstants.DELIVERY_MODE_SYNC;
        BackgroundJobVO job = backgroundJobSpi.start(BackgroundJobStartCommand.builder()
                .jobId(commandId)
                .sessionId(request.getSessionId())
                .runId(request.getRunId())
                .callId(request.getCallId())
                .toolName(tool.getName())
                .displayNameCn(displayName)
                .displayNameEn(displayName)
                .channel(BackgroundJobChannel.LOCAL_DEVICE.name())
                .connectionId(connectionId)
                .deviceId(targetDeviceId)
                .toolId(tool.getId())
                .argumentsJson(arguments)
                .timeoutSeconds((long) timeoutSec)
                .deliveryMode(deliveryMode)
                .build());

        try {
            streamService.publish(connectionId, new DeviceConnectionStreamEvent(
                    LocalToolConstants.EVENT_CALL, null, null, command));
        } catch (Exception e) {
            log.warn("Local tool command dispatch failed: tool={} connection={} jobId={}",
                    tool.getName(), connectionId, commandId, e);
            backgroundJobSpi.settle(BackgroundJobResult.builder()
                    .jobId(commandId)
                    .status(BackgroundJobStatus.FAILED.name())
                    .resultJson(error("local_tool_dispatch_failed", e.getMessage()))
                    .resultSummary(e.getMessage())
                    .errorCode("local_tool_dispatch_failed")
                    .errorMessage(e.getMessage())
                    .build());
        }
        String returnedJobId = job != null && job.getJobId() != null && !job.getJobId().isBlank()
                ? job.getJobId() : commandId;
        if (asyncTool) {
            return running(returnedJobId, BackgroundJobConstants.DETACHED_RECEIPT_MESSAGE);
        }
        return awaitSyncResult(returnedJobId, timeoutSec);
    }

    private String awaitSyncResult(String jobId, int timeoutSec) {
        // Give the executor a short grace beyond its own timeout so its terminal callback or
        // auto-background promotion settles first; the backend cancel path remains the fallback
        // for unresponsive executors.
        long waitMs = Math.max(1000L, Math.min((long) timeoutSec * 1000L + SYNC_RESULT_GRACE_MS, 55_000L));
        SyncWaitOutcome outcome = backgroundJobSpi.awaitSyncOutcome(jobId, waitMs);
        if (outcome instanceof SyncWaitOutcome.Detached) {
            return running(jobId, BackgroundJobConstants.DETACHED_RECEIPT_MESSAGE);
        }
        if (outcome instanceof SyncWaitOutcome.TimedOut) {
            return error(BackgroundJobConstants.TOOL_TIMEOUT_CODE, BackgroundJobConstants.TOOL_TIMEOUT_MESSAGE);
        }
        BackgroundJobVO settled = outcome instanceof SyncWaitOutcome.Terminal terminal ? terminal.job() : null;
        if (settled != null && BackgroundJobStatus.isTerminalCode(settled.getStatus())) {
            if (BackgroundJobStatus.SUCCEEDED.name().equals(settled.getStatus())) {
                String result = firstNonBlank(settled.getResultJson(), settled.getResultSummary());
                return result != null ? result : success("");
            }
            if (settled.getResultJson() != null && !settled.getResultJson().isBlank()) {
                return settled.getResultJson();
            }
            if (BackgroundJobStatus.TIMED_OUT.name().equals(settled.getStatus())) {
                return error(BackgroundJobConstants.TOOL_TIMEOUT_CODE, BackgroundJobConstants.TOOL_TIMEOUT_MESSAGE);
            }
            if (BackgroundJobStatus.CANCELLED.name().equals(settled.getStatus())) {
                return error(BackgroundJobConstants.TOOL_CANCELLED_CODE, BackgroundJobConstants.TOOL_CANCELLED_MESSAGE);
            }
            String code = settled.getErrorCode() != null && !settled.getErrorCode().isBlank()
                    ? settled.getErrorCode() : BackgroundJobConstants.UNKNOWN_ERROR;
            String message = settled.getErrorMessage() != null && !settled.getErrorMessage().isBlank()
                    ? settled.getErrorMessage() : code;
            return error(code, message);
        }
        return error(BackgroundJobConstants.TOOL_TIMEOUT_CODE, BackgroundJobConstants.TOOL_TIMEOUT_MESSAGE);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private LocalToolVO resolveTool(LocalToolExecutionRequest request, String toolKey, Long deviceId) {
        if (toolKey == null || toolKey.isBlank()
                || request.getUsername() == null || request.getUsername().isBlank()) {
            return null;
        }
        if (deviceId != null) {
            LocalToolVO tool = catalogSpi.findByDeviceAndName(request.getUsername(), toolKey, deviceId);
            if (tool != null) {
                return tool;
            }
        }
        if (request.getConnectionId() != null) {
            return catalogSpi.findByOwnerAndName(request.getUsername(), toolKey,
                    request.getConnectionId());
        }
        return null;
    }

    private String policyError(Long deviceId, String toolName) {
        if (policyMapper == null || deviceId == null || toolName == null) {
            return null;
        }
        AgentDevicePolicy policy = policyMapper.selectById(deviceId);
        if (policy == null) {
            return null;
        }
        if (Boolean.FALSE.equals(policy.getLocalToolsEnabled())) {
            return "local tools are disabled by the device policy";
        }
        if ((LocalToolConstants.TOOL_SHELL.equals(toolName)
                || LocalToolConstants.TOOL_SHELL_BACKGROUND.equals(toolName))
                && Boolean.FALSE.equals(policy.getShellEnabled())) {
            return "shell tools are disabled by the device policy";
        }
        if (LocalToolConstants.TOOL_COMPUTER.equals(toolName)
                && Boolean.FALSE.equals(policy.getComputerEnabled())) {
            return "computer control is disabled by the device policy";
        }
        if ((toolName.startsWith("video_") || toolName.equals("tts") || toolName.equals("job"))
                && Boolean.FALSE.equals(policy.getMediaEnabled())) {
            return "media tools are disabled by the device policy";
        }
        return null;
    }

    private String failWithRecord(LocalToolExecutionRequest request, Long connectionId,
                                  Long deviceId, Long toolId, String arguments,
                                  String code, String message) {
        if (runService != null) {
            try {
                runService.createPreflightFailure(connectionId, deviceId, toolId,
                        request.getSessionId(), request.getRunId(), request.getCallId(),
                        arguments, code, message);
            } catch (Exception e) {
                log.warn("Failed to persist local tool preflight failure: code={} error={}",
                        code, e.getMessage());
            }
        }
        return error(code, message);
    }

    private String localConnectionError(AgentDeviceConnection connection) {
        if (connection == null) {
            return "device connection does not exist";
        }
        if (!DeviceConnectionStatus.ACTIVE.equals(connection.getStatus())) {
            return "device connection is disabled";
        }
        if (!DevicePresence.online(connection.getStatus(), connection.getLastSeenAt(),
                LocalDateTime.now())) {
            return "device connection is offline; open AgentSphere Desktop and retry";
        }
        return null;
    }

    private static int timeoutSeconds(LocalToolVO tool) {
        int value = tool.getMaxTimeoutSec() == null
                ? LocalToolConstants.DEFAULT_TIMEOUT_SECONDS : tool.getMaxTimeoutSec();
        int max = tool.isAsync()
                ? LocalToolConstants.MAX_BACKGROUND_TIMEOUT_SECONDS
                : LocalToolConstants.MAX_TIMEOUT_SECONDS;
        return Math.max(1, Math.min(max, value));
    }

    private static String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String success(String summary) {
        LocalToolResultPayload body = new LocalToolResultPayload();
        body.setStatus(LocalToolConstants.STATUS_SUCCEEDED);
        body.setSummary(summary == null ? "" : summary);
        return json(body);
    }

    private static String running(String jobId, String summary) {
        LocalToolResultPayload body = new LocalToolResultPayload();
        body.setStatus(LocalToolConstants.STATUS_RUNNING);
        body.setJobId(jobId);
        body.setSummary(summary == null ? "" : summary);
        return json(body);
    }

    private static String error(String code, String message) {
        LocalToolResultPayload body = new LocalToolResultPayload();
        body.setStatus(LocalToolConstants.STATUS_FAILED);
        body.setError(message == null ? code : message);
        body.setErrorCode(code);
        body.setRetryable(false);
        body.setUserActionHint(userActionHint(code));
        return json(body);
    }

    private static String userActionHint(String code) {
        if (code == null) return null;
        return switch (code) {
            case LocalToolConstants.ERROR_DEVICE_NOT_SELECTED ->
                    "select a device for this session before using local tools";
            case LocalToolConstants.ERROR_CONNECTION_OFFLINE, LocalToolConstants.ERROR_DEVICE_OFFLINE ->
                    "open AgentSphere Desktop on the target device and retry";
            case LocalToolConstants.ERROR_LOCAL_RUNTIME_UNAVAILABLE ->
                    "enable and connect the desktop local tool runtime";
            case LocalToolConstants.ERROR_LOCAL_TOOL_DISABLED ->
                    "allow this tool in the device policy";
            case LocalToolConstants.ERROR_DRIVER_UNAVAILABLE ->
                    "start or install the required coding runtime on the device";
            default -> null;
        };
    }

    private static String json(LocalToolResultPayload body) {
        try {
            return JSON.writeValueAsString(body);
        } catch (Exception e) {
            return "{\"error\":\"local tool failed\"}";
        }
    }
}
