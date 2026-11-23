package com.ssafy.apseogage.financial.integration.infrastructure.seed;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.apseogage.financial.integration.domain.DemoSeedImportSources;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Explicit operator-scoped demo routing; never a fallback for a failed real provider.
 *
 * <p>Each business maps to one pinned dataset. {@code DEMO_SEED_BUSINESS_IDS} share the
 * {@code DEMO_SEED_DIRECTORY} dataset; {@code DEMO_SEED_ROUTES} adds {@code id=version@directory}
 * entries separated by {@code ;}, so two demo stores can run different fixtures at once. The
 * choice is by path, so fixtures that share a version label stay apart.
 */
@Component
public class DemoSeedRouting implements com.ssafy.apseogage.financial.integration.domain.BusinessDemoPort {
    private final Map<Long, SeedDatasets> routes = new HashMap<>();
    /** 화면 가져오기가 원본 파일을 다시 읽을 위치. 기동 때 검증한 디렉터리와 같다. */
    private final Map<Long, Path> directories = new HashMap<>();
    private final SeedDatasets dataset;
    public DemoSeedRouting(String ids, String directory, String version) { this(ids, directory, version, ""); }
    @Autowired
    public DemoSeedRouting(
            @Value("${DEMO_SEED_BUSINESS_IDS:}") String ids,
            @Value("${DEMO_SEED_DIRECTORY:}") String directory,
            @Value("${DEMO_SEED_VERSION:}") String version,
            @Value("${DEMO_SEED_ROUTES:}") String extra) {
        var businesses = ids.isBlank() ? java.util.List.<Long>of() : Arrays.stream(ids.split(","))
                .map(String::trim).map(Long::valueOf).distinct().toList();
        if (businesses.isEmpty()) {
            if (!directory.isBlank() || !version.isBlank()) throw new IllegalArgumentException("Demo dataset requires explicit business scope");
            dataset = null;
        } else {
            if (directory.isBlank() || version.isBlank()) throw new IllegalArgumentException("Demo scope requires a pinned dataset");
            dataset = SeedDatasets.fromDirectory(Path.of(directory), version);
            businesses.forEach(id -> route(id, dataset, Path.of(directory)));
        }
        for (String entry : extra.split(";")) {
            if (entry.isBlank()) continue;
            int eq = entry.indexOf('='), at = entry.indexOf('@');
            if (eq <= 0 || at <= eq + 1 || at == entry.length() - 1) throw new IllegalArgumentException("Invalid demo seed route");
            Path path = Path.of(entry.substring(at + 1).trim());
            route(Long.valueOf(entry.substring(0, eq).trim()), SeedDatasets.fromDirectory(path, entry.substring(eq + 1, at).trim()), path);
        }
    }
    private void route(long business, SeedDatasets seeds, Path directory) {
        if (business <= 0) throw new IllegalArgumentException("Invalid demo business scope");
        if (routes.putIfAbsent(business, seeds) != null) throw new IllegalArgumentException("Demo business routed twice");
        directories.put(business, directory);
    }
    public String version(long business) { return require(business).seedVersion(); }
    public com.ssafy.apseogage.financial.integration.domain.FinancialAccountPort accounts(long business) {
        return new com.ssafy.apseogage.financial.integration.infrastructure.mock.MockFinancialAccountAdapter(require(business));
    }
    public com.ssafy.apseogage.financial.integration.domain.HeldCardPort cards(long business) {
        return new com.ssafy.apseogage.financial.integration.infrastructure.mock.MockHeldCardAdapter(require(business));
    }
    public boolean enabled() { return !routes.isEmpty(); }
    public boolean matches(long business) { return routes.containsKey(business); }
    public SeedDatasets require(long business) {
        if (!matches(business)) throw new IllegalArgumentException("Business is not configured for this demo dataset");
        return routes.get(business);
    }
    public SeedDatasets forBusiness(long business, SeedDatasets fallback) { return routes.getOrDefault(business, fallback); }
    public SeedDatasets dataset() { return dataset; }

    /**
     * 운영자 스크립트가 올리던 POS CSV·정산 JSON 과 같은 바이트 (FR-DATA-021).
     *
     * <p>정산 JSON 은 호출할 때 다시 읽는다. 기동 뒤 파일이 바뀌었으면 manifest 해시가
     * 맞지 않으므로 적재하지 않고 거부한다 — 로더와 같은 규칙이다 (NFR-004).
     * POS CSV 는 검증된 POS 행으로 {@code generate_seed_200.pos_csv} 와 같은 바이트를 만든다.
     */
    public Optional<DemoSeedImportSources> importSources(long business) {
        if (!matches(business)) return Optional.empty();
        var fixture = routes.get(business).fixture();
        Path directory = directories.get(business);
        byte[] manifest = read(directory.resolve("manifest.json"));
        String manifestHash = sha256(manifest);
        if (!manifestHash.equals(fixture.heldCards().manifestHash()))
            throw new IllegalStateException("Seed manifest changed after startup");
        byte[] settlements = read(directory.resolve("raw/settlements.json"));
        String declared = null;
        try {
            for (var entry : new ObjectMapper().readTree(manifest).path("files"))
                if ("raw/settlements.json".equals(entry.path("path").asText())) declared = entry.path("sha256").asText();
        } catch (IOException e) {
            throw new UncheckedIOException("Seed manifest is unreadable", e);
        }
        if (!sha256(settlements).equals(declared)) throw new IllegalStateException("Seed settlements do not match manifest");
        return Optional.of(new DemoSeedImportSources(fixture.seedVersion(), manifestHash, posCsv(fixture), settlements));
    }

    /** POS_STANDARD 한글 열 이름, 영업여부 Y/N, {@code \n} 줄끝 — Python {@code csv.writer(lineterminator='\n')} 와 같다. */
    static byte[] posCsv(SeedFixture fixture) {
        var csv = new StringBuilder("영업일자,결제수단,총매출금액,취소금액,환불금액,순매출금액,주문건수,영업여부\n");
        for (var row : fixture.posRows())
            csv.append(row.salesDate()).append(',').append(row.paymentMethod()).append(',').append(row.grossSalesAmount()).append(',')
                .append(row.cancelAmount()).append(',').append(row.refundAmount()).append(',').append(row.netSalesAmount()).append(',')
                .append(row.orderCount()).append(',').append(row.businessDay() ? 'Y' : 'N').append('\n');
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Seed file is unreadable: " + file.getFileName(), e);
        }
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
