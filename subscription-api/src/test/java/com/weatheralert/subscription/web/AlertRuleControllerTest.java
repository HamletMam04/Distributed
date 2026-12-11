package com.weatheralert.subscription.web;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.common.message.Condition;
import com.weatheralert.subscription.domain.AlertRule;
import com.weatheralert.subscription.service.AlertRuleService;
import com.weatheralert.subscription.service.RuleNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Slice" test: {@code @WebMvcTest} starts only the web layer (this controller, filters, controller advice,
 * Jackson, validation). No database or RabbitMQ. The service is replaced by a Mockito mock
 * ({@code @MockitoBean}). It tests the HTTP contract: status codes, headers, JSON, validation errors.
 */
@WebMvcTest(AlertRuleController.class)
class AlertRuleControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AlertRuleService service;

    private static AlertRule rule() {
        AlertRule rule = new AlertRule(UUID.randomUUID(), "alice", "Berlin", Condition.TEMPERATURE_ABOVE, 30,
                ChannelType.WEBHOOK, "https://example.org/hook", Instant.parse("2026-07-14T12:00:00Z"));
        ReflectionTestUtils.setField(rule, "version", 0L);
        return rule;
    }

    @Test
    void createReturns201WithRelativeLocationAndBody() throws Exception {
        AlertRule rule = rule();
        when(service.create(any())).thenReturn(rule);

        mvc.perform(post("/api/rules")
                        .header("X-Correlation-Id", "cid-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"alice","city":"Berlin","condition":"TEMPERATURE_ABOVE",
                                 "threshold":30,"channel":"WEBHOOK","channelTarget":"https://example.org/hook"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/rules/" + rule.getId()))
                .andExpect(header().string("X-Correlation-Id", "cid-1"))
                .andExpect(jsonPath("$.id").value(rule.getId().toString()))
                .andExpect(jsonPath("$.city").value("Berlin"))
                .andExpect(jsonPath("$.createdAt").value("2026-07-14T12:00:00Z"));
    }

    @Test
    void invalidChannelTargetReturns400ProblemWithFieldError() throws Exception {
        mvc.perform(post("/api/rules")
                        .header("X-Correlation-Id", "cid-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"alice","city":"Berlin","condition":"TEMPERATURE_ABOVE",
                                 "threshold":30,"channel":"WEBHOOK","channelTarget":"not-a-url"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PROBLEM_JSON_VALUE))
                .andExpect(jsonPath("$.errors.channelTarget").value(containsString("http(s) URL")))
                .andExpect(jsonPath("$.correlationId").value("cid-2"));

        verify(service, never()).create(any());
    }

    @Test
    void missingRequiredFieldsAreAllReported() throws Exception {
        mvc.perform(post("/api/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"","condition":"TEMPERATURE_ABOVE","channel":"CONSOLE"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.userId").exists())
                .andExpect(jsonPath("$.errors.city").exists())
                .andExpect(jsonPath("$.errors.threshold").exists());
    }

    @Test
    void unknownConditionReturns400() throws Exception {
        mvc.perform(post("/api/rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":"alice","city":"Berlin","condition":"SNOWING",
                                 "threshold":1,"channel":"CONSOLE"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownRuleReturns404Problem() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.get(id)).thenThrow(new RuleNotFoundException(id));

        mvc.perform(get("/api/rules/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value(containsString(id.toString())))
                .andExpect(jsonPath("$.correlationId").exists());
    }

    @Test
    void listWithoutUserIdReturns400() throws Exception {
        mvc.perform(get("/api/rules"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteReturns204() throws Exception {
        mvc.perform(delete("/api/rules/{id}", UUID.randomUUID()))
                .andExpect(status().isNoContent());
    }

    @Test
    void deleteOfUnknownRuleReturns404() throws Exception {
        UUID id = UUID.randomUUID();
        doThrow(new RuleNotFoundException(id)).when(service).delete(id);

        mvc.perform(delete("/api/rules/{id}", id))
                .andExpect(status().isNotFound());
    }
}
