package com.weatheralert.notifier.web;

import com.weatheralert.common.message.ChannelType;
import com.weatheralert.notifier.persistence.Notification;
import com.weatheralert.notifier.persistence.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static com.weatheralert.notifier.TestAlerts.NOW;
import static com.weatheralert.notifier.TestAlerts.alert;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(NotificationQueryController.class)
class NotificationQueryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NotificationRepository repository;

    @Test
    void returnsTheUsersNotifications() throws Exception {
        Notification n = Notification.forAlert(alert(ChannelType.EMAIL, "alice@example.org"), NOW);
        n.startAttempt("Weather alert: Berlin", "body");
        n.markSent(NOW);
        when(repository.findByUserIdOrderByCreatedAtDesc("alice")).thenReturn(List.of(n));

        mvc.perform(get("/api/notifications").param("userId", "alice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].alertId").value(n.getAlertId().toString()))
                .andExpect(jsonPath("$[0].channel").value("EMAIL"))
                .andExpect(jsonPath("$[0].status").value("SENT"))
                .andExpect(jsonPath("$[0].attempts").value(1))
                .andExpect(jsonPath("$[0].sentAt").value("2026-07-14T13:05:00Z"));
    }

    @Test
    void missingUserIdIs400() throws Exception {
        mvc.perform(get("/api/notifications")).andExpect(status().isBadRequest());
    }
}
