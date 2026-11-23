package com.ssafy.apseogage.financial.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.financial.common.config.ClockConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.config.AdapterSelectionConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.config.IntegrationConfig;
import com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedDatasets;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SeedVersionSelectionTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration.class, JacksonAutoConfiguration.class))
            .withUserConfiguration(ClockConfig.class, IntegrationConfig.class, AdapterSelectionConfig.class);

    @Test void missingVersionKeepsExistingDataset() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SeedDatasets.class).seedVersion()).isEqualTo("1.0.0");
        });
    }

    @Test void explicitlySelectsNewClasspathDataset() {
        runner.withPropertyValues("apseogage.integration.seed-version=1.1.0").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SeedDatasets.class).seedVersion()).isEqualTo("1.1.0");
            assertThat(context.getBean(SeedDatasets.class).forBusiness(450L)
                    .transactions(java.time.LocalDate.of(2025, 9, 1), java.time.LocalDate.of(2026, 8, 31)))
                    .allSatisfy(row -> assertThat(row.externalRecordId()).startsWith("1.1.0:"));
        });
    }

    @Test void applicationYamlConnectsEnvironmentVersionToAdapter() {
        runner.withInitializer(context -> {
            try {
                var yaml = new org.springframework.boot.env.YamlPropertySourceLoader().load(
                        "application", new org.springframework.core.io.ClassPathResource("application.yml"));
                yaml.forEach(source -> context.getEnvironment().getPropertySources().addLast(source));
                context.getEnvironment().getPropertySources().addFirst(
                        new org.springframework.core.env.MapPropertySource("seed-test-env",
                                java.util.Map.of("SEED_VERSION", "1.1.0")));
            } catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
        }).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SeedDatasets.class).seedVersion()).isEqualTo("1.1.0");
        });
    }

    @Test void explicitlySelectsDirectoryDataset() throws Exception {
        String directory = Path.of(getClass().getResource("/seed/1.1.0/manifest.json").toURI())
                .getParent().toString();
        runner.withPropertyValues("apseogage.integration.seed-version=1.1.0",
                "apseogage.integration.seed-directory=" + directory).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SeedDatasets.class).seedVersion()).isEqualTo("1.1.0");
        });
    }

    @Test void directoryCannotSilentlyOverrideExpectedVersion() throws Exception {
        String directory = Path.of(getClass().getResource("/seed/1.1.0/manifest.json").toURI())
                .getParent().toString();
        runner.withPropertyValues("apseogage.integration.seed-version=1.0.0",
                "apseogage.integration.seed-directory=" + directory)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test void unavailableVersionCannotFallBackToOldDataset() {
        runner.withPropertyValues("apseogage.integration.seed-version=99.0.0")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test void blankVersionCannotSilentlyLoadAnotherDataset() {
        runner.withPropertyValues("apseogage.integration.seed-version= ")
                .run(context -> assertThat(context).hasFailed());
    }
}
