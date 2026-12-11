package com.weatheralert.acceptance;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;

/**
 * The entry point Maven sees. Failsafe runs classes named {@code *IT}; this one contains no test methods.
 * {@code @Suite} hands the work to the Cucumber engine: "run every .feature file in the package
 * {@code features} (the folder src/test/resources/features), with the step definitions found in this package".
 *
 * <p>Other Cucumber settings (execution order, report plugins) are in
 * {@code src/test/resources/junit-platform.properties}.
 */
@Suite
@IncludeEngines("cucumber")
@SelectPackages("features")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "com.weatheralert.acceptance")
public class AcceptanceIT {
}
