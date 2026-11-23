package com.ssafy.apseogage.financial.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import com.ssafy.apseogage.financial.integration.infrastructure.posfile.StandardPosFileParser;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import tools.jackson.databind.json.JsonMapper;

/** Runs the actual generator/CLI and production CSV parser; owned temporary files, no DB/provider network. */
@Tag("local-node-contract")
class GeneratedPosFixtureContractTest {
    @Test void harnessCliInvocationWritesTheActualCsvAndManifest(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
        var builder = new ProcessBuilder("node", BaselineE2eTest.posGeneratorScript().toString(),
                "--as-of-date", "2026-09-18", "--version", "pos-v1", "--seed", "42", "--output-dir", directory.toString());
        var inherited = new HashMap<>(builder.environment()); builder.environment().clear();
        for (String name : List.of("SystemRoot", "WINDIR", "TEMP", "TMP", "PATH"))
            if (inherited.containsKey(name)) builder.environment().put(name, inherited.get(name));
        builder.redirectErrorStream(true).redirectOutput(directory.resolve("summary.json").toFile());
        var process = builder.start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).isZero();
            assertThat(directory.resolve("pos-fixture.csv")).isRegularFile();
            assertThat(directory.resolve("pos-fixture.manifest.json")).isRegularFile();
            var summary = JsonMapper.builder().build().readTree(java.nio.file.Files.readString(directory.resolve("summary.json")));
            assertThat(summary.path("rows").asInt()).isEqualTo(766);
            byte[] manifest = java.nio.file.Files.readAllBytes(directory.resolve("pos-fixture.manifest.json"));
            assertThat(summary.path("provenance").path("manifestHash").asString()).isEqualTo(
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(manifest)));
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }
    @Test void generatedFixtureRoundTripsThroughThePublicImportParserWithItsManifestDigest() throws Exception {
        String module = Path.of(System.getProperty("baseline.e2e.posGenerator")).toUri().toASCIIString();
        var builder = new ProcessBuilder("node", "--input-type=module", "-e", """
            const {generatePosFixture}=await import(process.argv[1]);
            const generated=generatePosFixture({asOfDate:'2026-09-18',version:'pos-v1',seed:42});
            process.stdout.write(JSON.stringify(generated));
            """, module);
        var inherited = new HashMap<>(builder.environment()); builder.environment().clear();
        for (String name : List.of("SystemRoot", "WINDIR", "TEMP", "TMP", "PATH"))
            if (inherited.containsKey(name)) builder.environment().put(name, inherited.get(name));
        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        var process = builder.start();
        try {
            // Drain concurrently: a 766-row manifest exceeds the Windows pipe buffer.
            var output = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try { return process.getInputStream().readAllBytes(); }
                catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
            });
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("Generator completed").isTrue();
            assertThat(process.exitValue()).isZero();
            var fixture = JsonMapper.builder().build().readTree(output.get(5, TimeUnit.SECONDS));
            byte[] csv = fixture.path("csv").asString().getBytes(StandardCharsets.UTF_8);
            var parsed = new StandardPosFileParser().parsePublicFile(1L, new ByteArrayInputStream(csv));
            assertThat(parsed.totalRowCount()).isEqualTo(766);
            assertThat(parsed.invalidRows()).isEmpty();
            assertThat(parsed.sourceRows()).hasSize(766);
            assertThat(fixture.path("manifest").path("csvSha256").asString()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(csv)));
            assertThat(parsed.sourceRows().stream().mapToLong(row -> row.value().netSalesAmount()).sum()).isEqualTo(138_622_550);
        } finally { if (process.isAlive()) process.destroyForcibly(); }
    }
}
