package com.weatheralert.evaluator.service;

/**
 * What one reading caused. Used in the log line and in tests.
 *
 * @param rulesChecked active rules for the reading's city
 * @param alertsFired  rules whose condition became true (alert published)
 * @param rearmed      rules whose condition became false again (ready to fire next time)
 */
public record EvaluationResult(int rulesChecked, int alertsFired, int rearmed) {
}
