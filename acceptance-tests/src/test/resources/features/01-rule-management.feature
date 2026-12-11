# UC-01..UC-04: a user manages alert rules through the public REST API (the gateway).
# Synchronous: the answer is checked directly, no waiting.
Feature: Alert rule management
  As a user
  I want to create and read my alert rules
  So that the system knows which weather I want to hear about

  Scenario: Create and read back a rule
    When I create a rule for user "alice" in "Berlin" with TEMPERATURE_ABOVE 30 via CONSOLE
    Then the response status is 201
    And user "alice" has 1 rule for city "berlin"

  Scenario: Reject a webhook rule without a valid URL
    When I create a rule for user "alice" in "Berlin" with TEMPERATURE_ABOVE 30 via WEBHOOK to "not-a-url"
    Then the response status is 400
    And user "alice" has 0 rules for city "berlin"
