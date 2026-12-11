# UC-05 alternative flow: Open-Meteo is down.
# This file runs LAST (junit-platform.properties: lexical order): the failures below open the poller's
# circuit breaker for 60 seconds, which would slow down scenarios that need real readings.
Feature: Resilience
  As a user
  I want to keep managing my rules while the weather service is down
  And I must not get alerts based on weather that was never measured

  Scenario: An Open-Meteo outage does not break rule management
    Given Open-Meteo answers every forecast request with HTTP 503
    When I create a rule for user "alice" in "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK
    Then the response status is 201
    When the poller tries to fetch the weather 2 times
    Then the webhook receives no alert
    And user "alice" has 1 rule for city "berlin"
