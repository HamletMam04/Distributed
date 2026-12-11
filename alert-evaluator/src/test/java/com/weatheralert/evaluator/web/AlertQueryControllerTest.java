package com.weatheralert.evaluator.web;

import com.weatheralert.common.message.RuleChangedEvent;
import com.weatheralert.evaluator.persistence.RuleReplica;
import com.weatheralert.evaluator.persistence.TriggeredAlert;
import com.weatheralert.evaluator.persistence.TriggeredAlertRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static com.weatheralert.evaluator.TestData.NOW;
import static com.weatheralert.evaluator.TestData.created;
import static com.weatheralert.evaluator.TestData.reading;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web slice only: Spring MVC + this controller; the repository is a Mockito mock. */
@WebMvcTest(AlertQueryController.class)
class AlertQueryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TriggeredAlertRepository alerts;

    @Test
    void returnsTheUsersAlertsAsJson() throws Exception {
        RuleChangedEvent event = created(UUID.randomUUID());
        RuleReplica rule = RuleReplica.fromEvent(event, NOW);
        TriggeredAlert alert = new TriggeredAlert(UUID.randomUUID(), rule, reading(32.4), 32.4, NOW);
        when(alerts.findByUserIdOrderByTriggeredAtDesc("alice")).thenReturn(List.of(alert));

        mvc.perform(get("/api/alerts").param("userId", " alice "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].alertId").value(alert.getAlertId().toString()))
                .andExpect(jsonPath("$[0].condition").value("TEMPERATURE_ABOVE"))
                .andExpect(jsonPath("$[0].actualValue").value(32.4))
                .andExpect(jsonPath("$[0].unit").value("°C"))
                .andExpect(jsonPath("$[0].triggeredAt").value("2026-07-14T13:05:00Z"));
    }

    @Test
    void missingUserIdIsAProblemDetail400() throws Exception {
        mvc.perform(get("/api/alerts"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }
}
