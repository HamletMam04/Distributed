# UC-05..UC-07: the whole asynchronous chain.
#   Open-Meteo (WireMock) → weather-poller → RabbitMQ → alert-evaluator → RabbitMQ → notifier → webhook (WireMock)
# The poller polls every 2 seconds in these tests (docker-compose.acceptance.yml).
Feature: End-to-end alerting
  As a user with an alert rule
  I want to be notified when the weather crosses my threshold
  But only once per crossing, not on every poll

  Scenario: Heat alert is delivered to a webhook
    Given Open-Meteo reports 32.4 °C for "Berlin"
    And user "alice" has a rule for "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
    When the poller runs
    Then within 30 seconds the webhook receives an alert for "Berlin" with value 32.4
    And user "alice" has 1 notification with status SENT

  Scenario: No alert when the threshold is not crossed
    Given Open-Meteo reports 25.0 °C for "Berlin"
    And user "alice" has a rule for "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
    When the poller runs twice
    Then the webhook receives no alert
    And user "alice" has 0 notifications with status SENT

  Scenario: Alert fires only once while the condition stays true (edge trigger)
    Given Open-Meteo reports 32.4 °C for "Berlin"
    And user "alice" has a rule for "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
    When the poller runs 3 times
    Then the webhook receives exactly 1 alert
