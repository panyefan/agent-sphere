package com.buukle.agent.bootstrap.controller;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.buukle.agent.admin.spi.TenantScopeSpi;
import com.buukle.agent.bootstrap.support.TestMaps;
import com.buukle.agent.common.constant.ResourceScope;
import com.buukle.agent.common.context.TenantContext;
import com.buukle.agent.common.context.TenantScopeHolder;
import com.buukle.agent.common.resource.ExternalTenantContext;
import com.buukle.agent.common.resource.ExternalTenantResolver;
import com.buukle.agent.completions.domain.AgentCompletions;
import com.buukle.agent.completions.domain.AgentCompletionsCall;
import com.buukle.agent.completions.domain.AgentCompletionsPrompt;
import com.buukle.agent.completions.dtvo.ChatCompletionsResp;
import com.buukle.agent.completions.dtvo.CompletionsInput;
import com.buukle.agent.completions.exception.CompletionsErrorCode;
import com.buukle.agent.common.exception.BizException;
import com.buukle.agent.common.error.CommonErrorCode;
import com.buukle.agent.completions.repository.CompletionsMapper;
import com.buukle.agent.completions.repository.CompletionsPromptMapper;
import com.buukle.agent.completions.service.CompletionsCallService;
import com.buukle.agent.completions.service.CompletionsPromptService;
import com.buukle.agent.completions.service.impl.CompletionsServiceImpl;
import com.buukle.agent.model.dtvo.dto.complete.ChatCompletionRequestDTO;
import com.buukle.agent.model.dtvo.dto.complete.ChatMessageDTO;
import com.buukle.agent.model.dtvo.dto.complete.ChatMessagePartDTO;
import com.buukle.agent.model.dtvo.vo.ModelRouteFullVO;
import com.buukle.agent.model.dtvo.vo.ModelRouteVO;
import com.buukle.agent.model.spi.ApiKeySpi;
import com.buukle.agent.model.spi.RouteSpi;
import com.buukle.agent.runtime.kernel.config.RouteListBuilder;
import com.buukle.agent.runtime.kernel.model.invoke.KernelLlmService;
import com.buukle.agent.runtime.kernel.model.invoke.LlmInteractionMeta;
import com.buukle.agent.sso.spi.CallerAuth;
import com.buukle.agent.sso.spi.ResolvedIdentityVO;
import com.buukle.agent.sso.spi.SsoIdentitySpi;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Vision extension of the external completions endpoint: input.images (base64 data URLs) + task.
 * Seams under test (per ticket 05): CompletionsService.execute observed through the captured
 * ChatCompletionRequestDTO messages, the selected route/model, the recorded call and thrown errors.
 */
@ExtendWith(MockitoExtension.class)
class CompletionsVisionServiceTest {

    private static final CallerAuth AUTH = CallerAuth.of("insight", "svc-insight", "knowledgeVlm");
    private static final String PROVIDER_CODE = "insight";
    private static final Long ENTERPRISE_ID = 2L;
    private static final String IMAGE_A = "data:image/png;base64,QUJDRA==";
    private static final String IMAGE_B = "data:image/jpeg;base64,RUZHSA==";

    @Mock
    CompletionsMapper completionsMapper;
    @Mock
    CompletionsPromptMapper promptMapper;
    @Mock
    CompletionsPromptService completionsPromptService;
    @Mock
    CompletionsCallService completionsCallService;
    @Mock
    RouteListBuilder routeListBuilder;
    @Mock
    ApiKeySpi apiKeySpi;
    @Mock
    KernelLlmService llmService;
    @Mock
    SsoIdentitySpi ssoIdentitySpi;
    @Mock
    TenantScopeSpi tenantScopeSpi;
    @Mock
    ExternalTenantResolver externalTenantResolver;
    @Mock
    RouteSpi routeSpi;

    @InjectMocks
    CompletionsServiceImpl completionsService;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), AgentCompletions.class);
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), AgentCompletionsPrompt.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(completionsService, "callTimeout", Duration.ofSeconds(60));
        given(ssoIdentitySpi.resolveByCodeSubject("insight", "svc-insight"))
                .willReturn(ResolvedIdentityVO.of(1L, "svc-insight", "Insight Service"));
        lenient().when(externalTenantResolver.resolveForCaller(PROVIDER_CODE, 1L))
                .thenReturn(new ExternalTenantContext(
                        ENTERPRISE_ID, "acme", "Acme", "ENTERPRISE", ENTERPRISE_ID));
    }

    @AfterEach
    void tearDown() {
        TenantScopeHolder.clear();
        TenantContext.clear();
    }

    private AgentCompletions stubCompletions(String userPrompt) {
        AgentCompletions c = new AgentCompletions();
        c.setId(1L);
        c.setStatus("ACTIVE");
        c.setModelRouteId(10L);
        c.setActivePromptId(20L);
        c.setBusinessType("knowledgeVlm");
        c.setOwnerScope(ResourceScope.ENTERPRISE);
        c.setTenantId(ENTERPRISE_ID);
        given(completionsMapper.selectOne(any())).willReturn(c);

        AgentCompletionsPrompt prompt = new AgentCompletionsPrompt();
        prompt.setId(20L);
        prompt.setTenantId(ENTERPRISE_ID);
        prompt.setPromptUser(userPrompt);
        given(promptMapper.selectOne(any())).willReturn(prompt);
        return c;
    }

    private void stubEnterpriseRoute(Long routeId) {
        ModelRouteVO route = new ModelRouteVO();
        route.setId(routeId);
        route.setTenantId(ENTERPRISE_ID);
        route.setOwnerScope(ResourceScope.ENTERPRISE);
        given(routeSpi.getRoute(routeId)).willReturn(route);
    }

    private ModelRouteFullVO fullRoute(long id, String model, Boolean supportsAttachment) {
        ModelRouteFullVO route = new ModelRouteFullVO();
        route.setId(id);
        route.setApiKeyId(99L);
        route.setCompany("openai");
        route.setBaseUrl("https://api.example.com/v1");
        route.setModelName(model);
        route.setSupportsAttachment(supportsAttachment);
        return route;
    }

    private void stubSuccessLlm(String content) {
        KernelLlmService.InvokeResult result = new KernelLlmService.InvokeResult();
        result.setSuccess(true);
        result.setContent(content);
        given(llmService.invokeSync(anyString(), anyString(), anyString(), anyString(),
                any(), any(LlmInteractionMeta.class), anyLong())).willReturn(result);
    }

    private ChatCompletionRequestDTO capturedRequest() {
        ArgumentCaptor<ChatCompletionRequestDTO> reqCaptor = ArgumentCaptor.forClass(ChatCompletionRequestDTO.class);
        verify(llmService).invokeSync(anyString(), anyString(), anyString(), anyString(),
                reqCaptor.capture(), any(LlmInteractionMeta.class), anyLong());
        return reqCaptor.getValue();
    }

    @Test
    void execute_withImages_shouldOnlyUseAttachmentCapableRoutes() {
        stubCompletions("Task: {{task}}");
        stubEnterpriseRoute(10L);
        stubEnterpriseRoute(11L);
        ModelRouteFullVO textRoute = fullRoute(10L, "text-model", false);
        ModelRouteFullVO visionRoute = fullRoute(11L, "vision-model", true);
        given(routeListBuilder.fromRouteId(10L)).willReturn(List.of(textRoute, visionRoute));
        given(apiKeySpi.getApiKeyValue(99L)).willReturn("sk-test");
        stubSuccessLlm("vision content");

        ChatCompletionsResp resp = completionsService.execute(AUTH, CompletionsInput.of(
                TestMaps.map("task", "ocr", "images", List.of(IMAGE_A))));

        assertEquals("vision content", resp.getContent());
        assertEquals("vision-model", resp.getModel());
        // exactly one invoke, and it must target the vision route
        ArgumentCaptor<String> modelCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmService).invokeSync(anyString(), anyString(), anyString(), modelCaptor.capture(),
                any(), any(LlmInteractionMeta.class), anyLong());
        assertEquals("vision-model", modelCaptor.getValue());
    }

    @Test
    void execute_withImages_noAttachmentCapableRoute_shouldFailClosedWithoutLlmCall() {
        stubCompletions("Task: {{task}}");
        stubEnterpriseRoute(10L);
        given(routeListBuilder.fromRouteId(10L))
                .willReturn(List.of(fullRoute(10L, "text-model", false)));

        BizException ex = assertThrows(BizException.class, () -> completionsService.execute(AUTH,
                CompletionsInput.of(TestMaps.map("task", "ocr", "images", List.of(IMAGE_A)))));

        assertEquals(CompletionsErrorCode.NO_ATTACHMENT_CAPABLE_ROUTE.getCode(), ex.getErrorCode());
        verify(llmService, never()).invokeSync(anyString(), anyString(), anyString(), anyString(),
                any(), any(LlmInteractionMeta.class), anyLong());
    }

    @Test
    void execute_withImages_shouldKeepBase64OutOfPromptTextAndCallRecord() {
        stubCompletions("Input: {{input}}");
        stubEnterpriseRoute(10L);
        given(routeListBuilder.fromRouteId(10L))
                .willReturn(List.of(fullRoute(10L, "vision-model", true)));
        given(apiKeySpi.getApiKeyValue(99L)).willReturn("sk-test");
        stubSuccessLlm("ok");

        completionsService.execute(AUTH, CompletionsInput.of(
                TestMaps.map("task", "ocr", "images", List.of(IMAGE_A))));

        List<ChatMessageDTO> messages = capturedRequest().getMessages();
        List<?> parts = assertInstanceOf(List.class, messages.get(0).getContent());
        ChatMessagePartDTO textPart = (ChatMessagePartDTO) parts.get(0);
        // {{input}} serializes the input without the images key: no base64 in prompt text
        assertEquals("Input: {\"task\":\"ocr\"}", textPart.getText());

        ArgumentCaptor<AgentCompletionsCall> callCaptor = ArgumentCaptor.forClass(AgentCompletionsCall.class);
        verify(completionsCallService).record(callCaptor.capture());
        String recordedInput = callCaptor.getValue().getInput();
        assertFalse(recordedInput.contains("QUJDRA"));
        assertTrue(recordedInput.contains("[omitted 1 image(s)]"));
        assertTrue(recordedInput.contains("ocr"));
    }

    @Test
    void execute_invalidImages_shouldThrowParamInvalidWithoutLlmCall() {
        stubCompletions("Task: {{task}}");
        stubEnterpriseRoute(10L);
        given(routeListBuilder.fromRouteId(10L))
                .willReturn(List.of(fullRoute(10L, "vision-model", true)));

        List<Object> invalidVariants = List.of(
                "not-a-list",
                List.of("https://host.example/image.png"),
                List.of(IMAGE_A, 42),
                List.of(IMAGE_A, IMAGE_A, IMAGE_A, IMAGE_A, IMAGE_A, IMAGE_A));
        for (Object variant : invalidVariants) {
            BizException ex = assertThrows(BizException.class, () -> completionsService.execute(AUTH,
                    CompletionsInput.of(TestMaps.map("task", "ocr", "images", variant))));
            assertEquals(CommonErrorCode.PARAM_INVALID.getCode(), ex.getErrorCode());
        }
        verify(llmService, never()).invokeSync(anyString(), anyString(), anyString(), anyString(),
                any(), any(LlmInteractionMeta.class), anyLong());
    }

    @Test
    void execute_textOnly_shouldKeepPlainStringContentAndUnfilteredRoutes() {
        stubCompletions("Hello {{name}}");
        stubEnterpriseRoute(10L);
        given(routeListBuilder.fromRouteId(10L))
                .willReturn(List.of(fullRoute(10L, "text-model", null)));
        given(apiKeySpi.getApiKeyValue(99L)).willReturn("sk-test");
        stubSuccessLlm("text reply");

        ChatCompletionsResp resp = completionsService.execute(AUTH,
                CompletionsInput.of(TestMaps.map("name", "Alice")));

        assertEquals("text reply", resp.getContent());
        assertEquals("text-model", resp.getModel());
        List<ChatMessageDTO> messages = capturedRequest().getMessages();
        assertEquals(1, messages.size());
        assertEquals("Hello Alice", assertInstanceOf(String.class, messages.get(0).getContent()));

        ArgumentCaptor<AgentCompletionsCall> callCaptor = ArgumentCaptor.forClass(AgentCompletionsCall.class);
        verify(completionsCallService).record(callCaptor.capture());
        assertEquals("{\"name\":\"Alice\"}", callCaptor.getValue().getInput());
    }

    @Test
    void execute_emptyImagesList_shouldBehaveAsTextCall() {
        stubCompletions("Task: {{task}}");
        stubEnterpriseRoute(10L);
        given(routeListBuilder.fromRouteId(10L))
                .willReturn(List.of(fullRoute(10L, "text-model", false)));
        given(apiKeySpi.getApiKeyValue(99L)).willReturn("sk-test");
        stubSuccessLlm("text reply");

        ChatCompletionsResp resp = completionsService.execute(AUTH,
                CompletionsInput.of(TestMaps.map("task", "summarize", "images", List.of())));

        assertEquals("text-model", resp.getModel());
        List<ChatMessageDTO> messages = capturedRequest().getMessages();
        assertEquals("Task: summarize", assertInstanceOf(String.class, messages.get(0).getContent()));
    }

    @Test
    void execute_withImages_shouldInjectImageUrlPartsIntoUserMessage() {
        stubCompletions("Describe the images. Task: {{task}}");
        stubEnterpriseRoute(10L);
        given(routeListBuilder.fromRouteId(10L))
                .willReturn(List.of(fullRoute(10L, "vision-model", true)));
        given(apiKeySpi.getApiKeyValue(99L)).willReturn("sk-test");
        stubSuccessLlm("vision says hi");

        ChatCompletionsResp resp = completionsService.execute(AUTH, CompletionsInput.of(
                TestMaps.map("task", "read the table", "images", List.of(IMAGE_A, IMAGE_B))));

        assertEquals("vision says hi", resp.getContent());
        List<ChatMessageDTO> messages = capturedRequest().getMessages();
        assertEquals(1, messages.size());
        ChatMessageDTO user = messages.get(0);
        assertEquals("user", user.getRole());
        List<?> parts = assertInstanceOf(List.class, user.getContent());
        assertEquals(3, parts.size());
        ChatMessagePartDTO textPart = (ChatMessagePartDTO) parts.get(0);
        assertEquals(ChatMessagePartDTO.TYPE_TEXT, textPart.getType());
        assertEquals("Describe the images. Task: read the table", textPart.getText());
        ChatMessagePartDTO imagePartA = (ChatMessagePartDTO) parts.get(1);
        assertEquals(ChatMessagePartDTO.TYPE_IMAGE_URL, imagePartA.getType());
        assertEquals(IMAGE_A, imagePartA.getImageUrl().getUrl());
        ChatMessagePartDTO imagePartB = (ChatMessagePartDTO) parts.get(2);
        assertEquals(ChatMessagePartDTO.TYPE_IMAGE_URL, imagePartB.getType());
        assertEquals(IMAGE_B, imagePartB.getImageUrl().getUrl());
    }
}
