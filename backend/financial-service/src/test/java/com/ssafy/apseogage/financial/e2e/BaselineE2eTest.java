package com.ssafy.apseogage.financial.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Breaks on missing JWT/ownership, Outbox delivery, schema2 engine composition or frozen evidence.
 * All SQL is fixture setup/assertions on owned ephemeral resources; production services use HTTP.
 */
@Tag("baseline-e2e")
class BaselineE2eTest {
    private static final boolean CORE_E2E = Boolean.getBoolean("baseline.e2e.core");
    private static final boolean ANOMALY_E2E = Boolean.getBoolean("baseline.e2e.anomaly");
    private static final boolean RECOMMENDATION_E2E = Boolean.getBoolean("baseline.e2e.recommendation");
    private static final boolean RECOVERY_E2E = Boolean.getBoolean("baseline.e2e.recovery");
    private static final boolean AUTOMATIC_E2E = Boolean.getBoolean("baseline.e2e.automatic");
    private final String systemReadToken = UUID.randomUUID().toString() + UUID.randomUUID();
    private String approvedAssumptionsBody;
    private static final boolean SEED_ACCEPTANCE = Boolean.getBoolean("baseline.e2e.seedAcceptance");
    private static final boolean HELD_CARD_E2E = Boolean.getBoolean("baseline.e2e.heldCard");
    private static final boolean CAFE_ANOMALY_E2E = Boolean.getBoolean("baseline.e2e.cafeAnomaly");
    private static final boolean CAFE_AUTO_E2E = Boolean.getBoolean("baseline.e2e.cafeAutoBaseline");
    private static final boolean CAFE_SEED_E2E = Boolean.getBoolean("baseline.e2e.cafeSeed") || CAFE_ANOMALY_E2E || CAFE_AUTO_E2E;
    private final String cafeVersion = CAFE_ANOMALY_E2E || CAFE_AUTO_E2E ? (CAFE_AUTO_E2E ? "2.2." : "2.1.") + LocalDate.now(ZoneId.of("Asia/Seoul")).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) : "2.0.0";
    private final String cafeDirectory = System.getProperty(CAFE_AUTO_E2E ? "baseline.e2e.cafeAutoDirectory" : "baseline.e2e.cafeAnomalyDirectory", "");
    private static final String EMAIL = "baseline-owner@example.com";
    private static final String PASSWORD = "Baseline!2026";
    private static final String STORE_PUBLIC = "str_" + com.github.f4b6a3.ulid.UlidCreator.getUlid();
    private static final String SCENARIO_PUBLIC = "scn_" + com.github.f4b6a3.ulid.UlidCreator.getUlid();
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final JsonMapper json = JsonMapper.builder()
            .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final List<Process> children = new ArrayList<>();
    private final Map<String, ProcessBuilder> launchers = new HashMap<>();
    private final Map<String, Process> running = new HashMap<>();
    private final Path output = Path.of(System.getProperty("baseline.e2e.output"));
    private final Map<String,Integer> ports = new LinkedHashMap<>();
    private JdbcTemplate jdbc;
    private String kafkaBootstrapServers;
    private HttpHeaders lastHeaders;
    private String token, scope, businessPublic;
    private long business, store, user;
    private HeldCardLocalProvider heldCardProvider;
    private final LocalDate heldCardAsOf = LocalDate.now(KST);
    private GenericContainer<?> importStorage;
    private static final String LOCAL_BUCKET = "held-card-local-imports";

    @Test void preservesExactMaterialRateFromPublicJson() {
        var parsed = json.readTree("{\"rate\":0.289711911382889925}");
        assertThat(new java.math.BigDecimal(parsed.path("rate").asString()))
                .isEqualByComparingTo("0.289711911382889925");
    }

    @Test void authenticatedApprovalFlowsThroughKafkaAndEngineAndPreservesFrozenEvidence() throws Exception {
        if (CAFE_SEED_E2E && (CORE_E2E || HELD_CARD_E2E || SEED_ACCEPTANCE || RECOVERY_E2E))
            throw new IllegalArgumentException("cafeSeedE2e must run separately");
        if (CAFE_AUTO_E2E && CAFE_ANOMALY_E2E) throw new IllegalArgumentException("Cafe modes must run separately");
        if (ANOMALY_E2E && !CORE_E2E) throw new IllegalArgumentException("anomalyE2e requires coreE2e");
        if (HELD_CARD_E2E && (CORE_E2E || RECOVERY_E2E || SEED_ACCEPTANCE))
            throw new IllegalArgumentException("heldCardE2e must run separately from other modes");
        if (CORE_E2E && SEED_ACCEPTANCE)
            throw new IllegalArgumentException("coreE2e and seedPublicAcceptance must run separately");
        if (RECOVERY_E2E && !CORE_E2E)
            throw new IllegalArgumentException("recoveryE2e requires coreE2e");
        if (AUTOMATIC_E2E && (!CORE_E2E || RECOVERY_E2E))
            throw new IllegalArgumentException("automaticE2e requires coreE2e without recoveryE2e");
        if (RECOMMENDATION_E2E && (!CORE_E2E || RECOVERY_E2E || AUTOMATIC_E2E))
            throw new IllegalArgumentException("recommendationE2e requires coreE2e without recoveryE2e/automaticE2e");
        Files.createDirectories(output);
        try (var postgres = new PostgreSQLContainer<>("postgres:17.11")
                    .withDatabaseName("baseline_e2e").withUsername("fixture").withPassword(UUID.randomUUID().toString())
                    .withEnv("TZ", "Asia/Seoul").withCommand("postgres", "-c", "timezone=Asia/Seoul")
                    .withInitScript("db/init-test-schema.sql");
             var redis = new GenericContainer<>("redis:7.4.11").withExposedPorts(6379);
             var kafka = new KafkaContainer("apache/kafka:4.1.2");
             var provider = HELD_CARD_E2E ? new HeldCardLocalProvider(heldCardAsOf) : null;
             var minio = HELD_CARD_E2E || CAFE_SEED_E2E ? new GenericContainer<>("quay.io/minio/minio:RELEASE.2025-04-22T22-12-26Z")
                    .withEnv("MINIO_ROOT_USER", "local-fixture-access")
                    .withEnv("MINIO_ROOT_PASSWORD", "local-fixture-secret-only")
                    .withCommand("server", "/data").withExposedPorts(9000)
                    .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forHttp("/minio/health/ready").forPort(9000)) : null) {
            try {
                loopbackPorts(postgres); loopbackPorts(redis); loopbackPorts(kafka);
                postgres.start(); redis.start(); kafka.start();
                kafkaBootstrapServers = kafka.getBootstrapServers();
                heldCardProvider = provider; importStorage = minio;
                if (minio != null) {
                    loopbackPorts(minio); minio.start();
                    try (var s3 = software.amazon.awssdk.services.s3.S3Client.builder()
                            .endpointOverride(URI.create(storageEndpoint())).forcePathStyle(true)
                            .region(software.amazon.awssdk.regions.Region.AP_NORTHEAST_2)
                            .credentialsProvider(software.amazon.awssdk.auth.credentials.StaticCredentialsProvider.create(
                                    software.amazon.awssdk.auth.credentials.AwsBasicCredentials.create("local-fixture-access", "local-fixture-secret-only")))
                            .httpClientBuilder(software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient.builder())
                            .build()) {
                        // No public policy or ACL: only the owned service credential can read originals.
                        s3.createBucket(b -> b.bucket(LOCAL_BUCKET));
                    }
                }
                jdbc = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
                var modules = new ArrayList<>(List.of("auth-service", "financial-service", "simulation-service"));
                if (CORE_E2E || CAFE_ANOMALY_E2E) modules.add("notification-service");
                modules.add("gateway-api");
                for (String module : modules)
                    ports.put(module, freePort());
                var generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048);
                var pair = generator.generateKeyPair();
                for (String module : modules) {
                    launch(module, postgres, redis, kafka, pair);
                    healthy(module);
                }
                setupIdentityAndSources();
                System.out.println("BASELINE_E2E_STACK_HEALTHY gateway=" + base("gateway-api") + " email=" + EMAIL);
                if (CAFE_SEED_E2E) {
                    if (CAFE_ANOMALY_E2E) request("PUT", "/api/v1/businesses/" + businessPublic + "/notification-preferences",
                            "{\"autoReevaluationEnabled\":false,\"inAppAlertEnabled\":true,\"pushEnabled\":false}", 200);
                    verifyCafeSeedPublicChain();
                    if (CAFE_ANOMALY_E2E) verifyCafeAnomalyPublicChain();
                }
                else if (HELD_CARD_E2E) verifyHeldCardPublicChain();
                else if (SEED_ACCEPTANCE) verifySeedPublicChain(); else verifyPublicChain();
                int hold = Integer.parseInt(System.getProperty("baseline.e2e.holdSeconds", "0"));
                if (hold < 0 || hold > 1800) throw new IllegalArgumentException("holdSeconds must be 0..1800");
                if (hold > 0) {
                    Path release = output.resolve("release-browser-hold-" + UUID.randomUUID());
                    System.out.println("BASELINE_E2E_BROWSER_READY gateway=" + base("gateway-api") + " email=" + EMAIL
                            + " scope=" + scope + " holdSeconds=" + hold + " release=" + release);
                    long deadline = System.nanoTime() + Duration.ofSeconds(hold).toNanos();
                    while (!Files.exists(release) && System.nanoTime() < deadline) TimeUnit.MILLISECONDS.sleep(500);
                }
            } finally {
                Collections.reverse(children);
                for (Process child : children) {
                    child.destroy();
                    if (!child.waitFor(15, TimeUnit.SECONDS)) { child.destroyForcibly(); child.waitFor(10, TimeUnit.SECONDS); }
                }
            }
        }
    }

    private void launch(String module, PostgreSQLContainer<?> pg, GenericContainer<?> redis, KafkaContainer kafka, KeyPair key) throws Exception {
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-Xmx384m", "-Duser.timezone=Asia/Seoul", "-jar", System.getProperty("baseline.e2e.jar." + module),
                "--server.address=127.0.0.1", "--server.port=" + ports.get(module),
                "--spring.config.location=classpath:/application.yml,optional:classpath:/application-api.yml",
                "--spring.profiles.active=" + (module.equals("financial-service") ? "api,batch" : "api"),
                "--spring.flyway.enabled=true", "--spring.data.redis.host=" + redis.getHost(),
                "--spring.data.redis.port=" + redis.getMappedPort(6379), "--spring.kafka.bootstrap-servers=" + kafka.getBootstrapServers(),
                "--spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer",
                "--spring.kafka.producer.value-serializer=org.apache.kafka.common.serialization.StringSerializer",
                "--spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
                "--spring.kafka.consumer.value-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
                "--spring.kafka.consumer.auto-offset-reset=earliest", "--spring.kafka.consumer.enable-auto-commit=false",
                "--spring.kafka.listener.ack-mode=record", "--apseogage.auth.base-url=" + base("auth-service"),
                "--apseogage.financial.base-url=" + base("financial-service"), "--apseogage.simulation.base-url=" + base("simulation-service"),
                "--apseogage.notification.base-url=" + (CORE_E2E || CAFE_ANOMALY_E2E ? base("notification-service") : "http://127.0.0.1:1"), "--apseogage.ai.base-url=",
                "--apseogage.kafka.consumer.enabled=true", "--apseogage.outbox.scheduler.enabled=true",
                "--apseogage.twin.refresh.enabled=false", "--apseogage.reevaluation.automatic.enabled=false",
                "--apseogage.sync.scheduler.enabled=" + (SEED_ACCEPTANCE || HELD_CARD_E2E || CAFE_SEED_E2E), "--apseogage.integration.seed-version=" + (CAFE_SEED_E2E ? cafeVersion : SEED_ACCEPTANCE ? "1.1.0" : "1.0.0"), "--apseogage.transaction.normalization-scheduler.enabled=false",
                "--apseogage.settlement.expectation-scheduler.enabled=false", "--apseogage.baseline.worker.enabled=true",
                "--apseogage.auth.jwt.enabled=true", "--apseogage.gateway.jwt.enabled=true",
                "--apseogage.integration.financial.adapter=" + (HELD_CARD_E2E ? "real" : "mock"), "--apseogage.integration.pos.adapter=mock",
                "--apseogage.integration.settlement.adapter=mock"));
        if ((CAFE_ANOMALY_E2E || CAFE_AUTO_E2E) && module.equals("financial-service"))
            command.add("--apseogage.integration.seed-directory=" + cafeDirectory);
        if (HELD_CARD_E2E && module.equals("financial-service")) command.addAll(List.of(
                "--apseogage.integration.financial.ssafy.base-url=" + heldCardProvider.baseUrl(),
                "--apseogage.integration.financial.ssafy.api-key=synthetic-app-key",
                "--apseogage.integration.account-token-secret=local-held-card-token-secret"));
        if (RECOMMENDATION_E2E && module.equals("simulation-service"))
            command.add("--apseogage.optimization.n-target=4");
        var builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.resolve(module + ".log").toFile());
        // Allowlist OS plumbing only. Never inherit provider/storage/JWT credentials or .env settings.
        var env = builder.environment(); var inherited = new HashMap<>(env); env.clear();
        for (String name : List.of("SystemRoot", "WINDIR", "TEMP", "TMP", "PATH"))
            if (inherited.containsKey(name)) env.put(name, inherited.get(name));
        env.put("AUTH_INTERNAL_BASE_URL", base("auth-service"));
        if (AUTOMATIC_E2E && Set.of("financial-service", "simulation-service").contains(module))
            env.put("AUTOMATIC_REEVALUATION_SERVICE_TOKEN", systemReadToken);
        env.put("JWT_PUBLIC_KEY_BASE64", pem("PUBLIC KEY", key.getPublic().getEncoded()));
        if (module.equals("auth-service")) env.put("JWT_PRIVATE_KEY_BASE64", pem("PRIVATE KEY", key.getPrivate().getEncoded()));
        if ((HELD_CARD_E2E || CAFE_SEED_E2E) && module.equals("financial-service")) {
            env.put("S3_BUCKET_NAME", LOCAL_BUCKET); env.put("S3_ENDPOINT", storageEndpoint());
            env.put("S3_PATH_STYLE_ACCESS", "true"); env.put("AWS_REGION", "ap-northeast-2");
            env.put("AWS_ACCESS_KEY_ID", "local-fixture-access"); env.put("AWS_SECRET_ACCESS_KEY", "local-fixture-secret-only");
            env.put("AWS_EC2_METADATA_DISABLED", "true");
        }
        if (!module.equals("gateway-api")) {
            env.put("SPRING_DATASOURCE_URL", pg.getJdbcUrl()); env.put("SPRING_DATASOURCE_USERNAME", pg.getUsername());
            env.put("SPRING_DATASOURCE_PASSWORD", pg.getPassword());
        }
        launchers.put(module, builder);
        var process = builder.start();
        running.put(module, process);
        children.add(process);
    }

    private void stopOwned(String module) throws Exception {
        Process process = running.remove(module);
        if (process != null) {
            process.destroyForcibly();
            assertThat(process.waitFor(20, TimeUnit.SECONDS)).as(module + " stopped").isTrue();
        }
    }

    private void restartOwned(String module, boolean pauseDispatch) throws Exception {
        stopOwned(module);
        ProcessBuilder original = launchers.get(module);
        var command = new ArrayList<>(original.command());
        if (pauseDispatch) {
            command.removeIf(arg -> arg.startsWith("--apseogage.kafka.consumer.enabled="));
            command.add("--apseogage.kafka.consumer.enabled=false");
            command.add("--apseogage.job.dispatch-sweep.enabled=false");
        }
        var builder = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(output.resolve(module + ".log").toFile()));
        builder.environment().clear();
        builder.environment().putAll(original.environment());
        var process = builder.start();
        running.put(module, process);
        children.add(process);
        healthy(module);
    }

    private void healthy(String module) {
        await().alias(module + " health; log=" + output.resolve(module + ".log")).atMost(Duration.ofSeconds(120))
                .pollInterval(Duration.ofSeconds(1)).ignoreExceptions().untilAsserted(() -> {
                    var response = http.send(HttpRequest.newBuilder(URI.create(base(module) + "/actuator/health"))
                            .timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
                    assertThat(response.statusCode()).isEqualTo(200);
                });
    }

    private void setupIdentityAndSources() throws Exception {
        request("POST", "/api/v1/auth/signup", """
                {"email":"baseline-owner@example.com","password":"Baseline!2026","nickname":"통합검증","termsAgreed":true}
                """, 201, "Idempotency-Key", UUID.randomUUID().toString());
        user = jdbc.queryForObject("select user_id from core.app_user where email=?", Long.class, EMAIL);
        // External identity verification is fixture setup; Auth itself issues the verified JWT on login.
        jdbc.update("""
                insert into core.user_identity(user_id,identity_type,identity_hash,verified_at,created_at,public_id,verification_status)
                values(?,'CI','synthetic-baseline-ci-not-a-person',now(),now(),?,'VERIFIED')
                """, user, "iv_" + com.github.f4b6a3.ulid.UlidCreator.getUlid());
        token = request("POST", "/api/v1/auth/login", """
                {"email":"baseline-owner@example.com","password":"Baseline!2026"}
                """, 200).path("accessToken").asString();
        var created = request("POST", "/api/v1/businesses", """
                {"name":"격리 검증 매장","industry":"CAFE","minimumReserveAmount":999,"openedOn":"2020-01-01"}
                """, 201, "Idempotency-Key", UUID.randomUUID().toString());
        businessPublic = created.path("businessId").asString();
        business = jdbc.queryForObject("select business_id from core.business where public_id=?", Long.class, businessPublic);
        user = jdbc.queryForObject("select user_id from core.app_user where email=?", Long.class, EMAIL);
        if (HELD_CARD_E2E || CAFE_SEED_E2E) {
            var createdStore = request("POST", "/api/v1/businesses/" + businessPublic + "/stores",
                    "{\"name\":\"로컬 카드 검증 카페\",\"openedAt\":\"2020-01-01\"}", 201,
                    "Idempotency-Key", UUID.randomUUID().toString());
            String publicStore = createdStore.path("storeId").asString();
            store = jdbc.queryForObject("select store_id from core.store where public_id=?", Long.class, publicStore);
            scope = "/api/v1/businesses/" + businessPublic + "/stores/" + publicStore;
            // Only non-secret provider identity is a Financial fixture; no financial observations are seeded.
            if (HELD_CARD_E2E) jdbc.update("insert into financial.provider_business_identity(business_id,business_public_id) values(?,?)", business, businessPublic);
            return;
        }
        String storePublic = STORE_PUBLIC;
        store = jdbc.queryForObject("""
                insert into core.store(name,status,is_primary,created_at,updated_at,business_id,public_id,
                  industry,minimum_reserve_amount)
                values('격리 검증 매장','ACTIVE',true,now(),now(),?,?,'CAFE',999) returning store_id
                """, Long.class, business, storePublic);
        scope = "/api/v1/businesses/" + businessPublic + "/stores/" + storePublic;
        if (SEED_ACCEPTANCE) { ingestSeed(); return; }
        long source = jdbc.queryForObject("""
                insert into financial.data_source(business_id,store_id,source_type,connection_status,is_mock,public_id,
                  provides_item_level_sales,provider,created_at,updated_at)
                values(?,?,'POS','DISCONNECTED',true,?,false,'TOSS_PLACE',now(),now()) returning data_source_id
                """, Long.class, business, store, "ds_" + com.github.f4b6a3.ulid.UlidCreator.getUlid());
        jdbc.update("""
                insert into financial.financial_account(business_id,store_id,data_source_id,current_balance,is_primary,verification_status,created_at,updated_at)
                values(?,?,?,10000,false,'VERIFIED',now(),now())
                """, business, store, source);
        LocalDate today = LocalDate.now(KST);
        jdbc.update("""
                insert into financial.pos_daily_sales(sales_date,day_of_week,is_business_day,payment_method,gross_sales_amount,cancel_amount,refund_amount,
                  net_sales_amount,order_count,created_at,updated_at,business_id,data_source_id,store_id)
                values(?,'MONDAY',true,'CARD',1000,0,0,1000,1,now()-interval '1 day',now()-interval '1 day',?,?,?)
                """, java.sql.Date.valueOf(today.minusDays(1)), business, source, store);
        // 10 prior-month observed bank rows ensure actual detail pagination, with a literal 5,000 - 500 = 4,500 total.
        LocalDate day = YearMonth.from(today).minusMonths(1).atDay(15);
        for (int i=0;i<10;i++) jdbc.update("""
                insert into financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,occurred_at,source_type,
                  affects_cash_balance,is_excluded,is_one_time,created_at,updated_at,classification_source,user_confirmed,review_status,public_id,category)
                values(?,?,'BANK_TRANSACTION',?,?,'OBSERVED',?,'BANK',true,false,false,now()-interval '2 days',now()-interval '2 days',
                  'UNCLASSIFIED',true,'NEEDS_REVIEW',?,'UNKNOWN')
                """, business, store, i%2==0?"IN":"OUT", i%2==0?1000:100,
                Timestamp.from(day.atTime(12,i).atZone(KST).toInstant()), "cfe_" + com.github.f4b6a3.ulid.UlidCreator.getUlid());
    }


    private void verifyHeldCardPublicChain() throws Exception {
        String businessPath = "/api/v1/businesses/" + businessPublic;
        var accounts = request("GET", businessPath + "/bank-accounts?provider=SSAFY_FINANCE", null, 200).path("accounts");
        assertThat(accounts.size()).isEqualTo(1);
        var verification = request("POST", businessPath + "/bank-account-verifications", json.writeValueAsString(Map.of(
                "provider", "SSAFY_FINANCE", "adapterMode", "REAL", "accountId", accounts.get(0).path("accountId").asString())),
                201, "Idempotency-Key", UUID.randomUUID().toString());
        String verificationId = verification.path("verificationId").asString();
        assertThat(request("POST", businessPath + "/bank-account-verifications/" + verificationId + "/verify",
                "{\"verificationCode\":\"1234\"}", 200).path("status").asString()).isEqualTo("VERIFIED");
        var bank = request("POST", businessPath + "/data-sources", json.writeValueAsString(Map.of("type", "BANK_ACCOUNT",
                "provider", "SSAFY_FINANCE", "adapterMode", "REAL", "ownershipVerificationId", verificationId)),
                201, "Idempotency-Key", UUID.randomUUID().toString());
        syncSource(bank.path("dataSourceId").asString());
        long balance = jdbc.queryForObject("select sum(current_balance) from financial.financial_account where business_id=? and verification_status='VERIFIED'", Long.class, business);
        assertThat(balance).isEqualTo(1_000_000);
        long cashRows = jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=?", Long.class, business);

        var cards = request("GET", businessPath + "/held-cards", null, 200).path("cards");
        assertThat(cards.size()).isEqualTo(1);
        var connection = request("POST", businessPath + "/held-card-connections",
                json.writeValueAsString(Map.of("selectionToken", cards.get(0).path("selectionToken").asString())),
                200, "Idempotency-Key", UUID.randomUUID().toString());
        String source = connection.path("dataSourceId").asString();
        syncSource(source);
        var history = request("GET", businessPath + "/data-sources/" + source + "/held-card-transactions", null, 200);
        assertThat(history.path("totalElements").asLong()).isEqualTo(2);
        var amounts = new ArrayList<Long>();
        for (var row : history.path("items")) amounts.add(row.path("amount").asLong());
        assertThat(amounts).containsExactlyInAnyOrder(12000L, 18000L);
        assertThat(history.path("coverageStatus").asString()).isEqualTo("UNKNOWN");
        assertThat(history.path("analysisApplied").asBoolean()).isFalse();
        assertNoProviderSecrets(history.toString());
        assertThat(request("GET", businessPath + "/data-sources/" + source + "/held-card-bills", null, 200).path("totalElements").asLong()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from financial.held_card_transaction where data_source_id=(select data_source_id from financial.data_source where public_id=?)", Long.class, source)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=?", Long.class, business)).isEqualTo(cashRows);
        assertThat(jdbc.queryForObject("select sum(current_balance) from financial.financial_account where business_id=?", Long.class, business)).isEqualTo(balance);
        // Repeat the actual collection path: stable IDs must not duplicate stored card evidence.
        syncSource(source);
        assertThat(request("GET", businessPath + "/data-sources/" + source + "/held-card-transactions", null, 200).path("totalElements").asLong()).isEqualTo(2);

        LocalDate today = heldCardAsOf;
        var fixture = importGeneratedPos(today);
        long initialVersion = buildSeedTwin("INITIAL");
        var twin = request("GET", scope + "/twins/current", null, 200);
        assertThat(twin.path("currentCash").asLong()).isEqualTo(balance);
        var initial = request("GET", scope + "/baseline?twinVersion=" + initialVersion + "&include=monthly,daily", null, 200);
        assertThat(initial.path("simulationReady").asBoolean()).isFalse();
        var evidence = initial.path("forecastBasis").path("heldCardEvidence");
        assertThat(evidence.size()).isEqualTo(2);
        var month = YearMonth.from(today);
        var payments = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < evidence.size(); i++) {
            var item = evidence.get(i);
            payments.add(Map.of("id", "held-" + i, "category", "OTHER", "amount", item.path("amount").asLong(),
                    "dueDate", month.plusMonths(1).atDay(15).toString(), "state", "PENDING",
                    "heldCardEvidenceKey", item.path("evidenceKey").asString(), "heldCardPaymentTreatment", "ADDITIONAL_OBLIGATION"));
        }
        // These are explicit test assumptions, not inferred operating costs or bank reconciliation.
        var assumptions = new LinkedHashMap<String, Object>();
        assumptions.put("schemaVersion", 1); assumptions.put("effectiveFrom", month.atDay(1).toString());
        assumptions.put("effectiveTo", month.plusMonths(11).atEndOfMonth().toString());
        assumptions.put("revenue", Map.of("sourceScope", "POS_ONLY", "acceptedPartialHistory", true, "seasonality", Map.of(),
                "confirmedClosedDates", List.of(), "currentDay", Map.of("date", today.toString(), "remainingRevenue", 0)));
        assumptions.put("costs", List.of()); assumptions.put("receipts", List.of(Map.of("id", "cash", "share", 1, "delayDays", 0, "feeRate", 0)));
        assumptions.put("otherPayments", payments);
        assumptions.put("confirmations", Map.of("operatingCosts", "NONE", "receipts", "CONFIRMED", "debtPayments", "NONE", "taxPayments", "NONE",
                "otherPayments", "CONFIRMED", "cashScope", "CONFIRMED", "reconciliation", "CONFIRMED"));
        assumptions.put("taxReserveAmount", 0);
        var approved = request("PUT", scope + "/twins/current/assumptions", json.writeValueAsString(Map.of("userConfirmed", true, "baselineAssumptions", assumptions)),
                200, "If-Match", Long.toString(initialVersion), "Idempotency-Key", UUID.randomUUID().toString());
        long version = approved.path("twinVersion").asLong();
        assertThat(version).isGreaterThan(initialVersion);
        String frozenPath = scope + "/baseline?twinVersion=" + version + "&include=monthly,daily";
        await().atMost(Duration.ofSeconds(120)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET", frozenPath, null, 200).path("calculation").path("status").asString()).isEqualTo("SUCCEEDED"));
        var completed = request("GET", frozenPath, null, 200);
        assertThat(completed.path("twinVersion").asLong()).isEqualTo(version);
        assertThat(completed.path("simulationReady").asBoolean()).isTrue();
        assertThat(completed.path("monthly").size()).isEqualTo(12);
        assertThat(completed.path("forecastBasis").path("dataQuality").path("cashCoverage").asString()).isEqualTo("INCOMPLETE");
        var provenance = completed.path("forecastBasis").path("dataProvenance");
        assertThat(provenance.path("testDataBased").asBoolean()).isTrue();
        assertThat(provenance.path("kinds").toString()).contains("TEST_FIXTURE", "EDUCATIONAL_PROVIDER");
        assertThat(provenance.path("datasets").get(0).path("datasetVersion").asString()).isEqualTo("held-card-e2e-v1");
        assertThat(provenance.path("datasets").get(0).path("manifestHash")).isEqualTo(fixture.path("provenance").path("manifestHash"));
        for (int i = 0; i < 12; i++) {
            var out = completed.path("monthly").get(i).path("cashOut");
            assertThat(out.isIntegralNumber()).isTrue();
            assertThat(out.asLong()).isEqualTo(i == 1 ? 30000 : 0);
        }
        assertThat(jdbc.queryForObject("select count(*) from simulation.baseline_calculation where business_id=? and twin_version=? and status='SUCCEEDED'", Long.class, business, version)).isEqualTo(1);
        var storedResult = readStoredBaselineResult(version);
        assertThat(storedResult.path("twinVersion").asLong()).isEqualTo(version);
        assertThat(storedResult.path("monthly").size()).isEqualTo(12);
        assertThat(storedResult.path("dataProvenance")).isEqualTo(provenance);
        assertThat(storedResult.path("dataProvenance").path("testDataBased").asBoolean()).isTrue();
        heldCardProvider.correctFirstPurchase();
        syncSource(source);
        assertThat(request("GET", businessPath + "/data-sources/" + source + "/held-card-transactions", null, 200).path("items").toString()).contains("13000");
        assertThat(request("GET", frozenPath, null, 200)).isEqualTo(completed);
        assertThat(readStoredBaselineResult(version)).isEqualTo(storedResult);
        assertThat(jdbc.queryForObject("select sum(current_balance) from financial.financial_account where business_id=?", Long.class, business)).isEqualTo(balance);
        for (String table : List.of("held_card_link", "held_card_transaction", "held_card_bill", "held_card_evidence_revision", "source_record")) {
            for (String row : jdbc.queryForList("select to_jsonb(t)::text from financial." + table
                    + " t where data_source_id=(select data_source_id from financial.data_source where public_id=?)", String.class, source))
                assertNoProviderSecrets(row);
        }
        assertNoProviderSecrets(completed.toString());
        assertNoProviderSecrets(storedResult.toString());
        for (String module : ports.keySet()) assertNoProviderSecrets(Files.readString(output.resolve(module + ".log")));
        System.out.println("HELD_CARD_LOCAL_E2E_VERIFIED provider=LOOPBACK_SYNTHETIC adapter=REAL importedRows=" + fixture.path("rows").asInt()
                + " twinVersion=" + version + " months=12 cashCoverage=INCOMPLETE");
    }

    private void verifyCafeSeedPublicChain() throws Exception {
        var seed = CAFE_ANOMALY_E2E || CAFE_AUTO_E2E
                ? com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromDirectory(Path.of(cafeDirectory), cafeVersion)
                : com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromClasspath(cafeVersion);
        String bp = "/api/v1/businesses/" + businessPublic;
        var accounts = request("GET", bp + "/bank-accounts?provider=MOCK", null, 200).path("accounts");
        assertThat(accounts.size()).isEqualTo(2);
        for (var account : accounts) {
            var verification = request("POST", bp + "/bank-account-verifications", json.writeValueAsString(Map.of(
                    "provider", "MOCK", "adapterMode", "MOCK", "accountId", account.path("accountId").asString())),
                    201, "Idempotency-Key", UUID.randomUUID().toString());
            request("POST", bp + "/bank-account-verifications/" + verification.path("verificationId").asString() + "/verify",
                    "{\"verificationCode\":\"1234\"}", 200);
            var connected = request("POST", bp + "/data-sources", json.writeValueAsString(Map.of(
                    "type", "BANK_ACCOUNT", "provider", "MOCK", "adapterMode", "MOCK", "seedVersion", cafeVersion,
                    "ownershipVerificationId", verification.path("verificationId").asString())),
                    201, "Idempotency-Key", UUID.randomUUID().toString());
            syncSource(connected.path("dataSourceId").asString());
        }
        long cashRows = jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=?", Long.class, business);
        long balance = seed.closingBalances().values().stream().mapToLong(Long::longValue).sum();
        assertThat(jdbc.queryForObject("select sum(current_balance) from financial.financial_account where business_id=?", Long.class, business)).isEqualTo(balance);
        assertThat(jdbc.queryForObject("select count(*) from financial.financial_account where business_id=? and verification_status='VERIFIED'", Long.class, business)).isEqualTo(2);
        var candidates = request("GET", bp + "/held-cards", null, 200);
        assertThat(candidates.path("provenance").asString()).isEqualTo("TEST_FIXTURE");
        assertThat(candidates.path("datasetVersion").asString()).isEqualTo(cafeVersion);
        assertThat(candidates.path("cards").size()).isEqualTo(2);
        var sources = new ArrayList<String>();
        for (var card : candidates.path("cards")) {
            var connected = request("POST", bp + "/held-card-connections",
                    json.writeValueAsString(Map.of("selectionToken", card.path("selectionToken").asString())),
                    200, "Idempotency-Key", UUID.randomUUID().toString());
            String source = connected.path("dataSourceId").asString(); sources.add(source);
            syncSource(source);
            var history = request("GET", bp + "/data-sources/" + source + "/held-card-transactions", null, 200);
            assertThat(history.path("manifestHash").asString()).isEqualTo(seed.heldCards().manifestHash());
            assertThat(history.path("analysisApplied").asBoolean()).isFalse();
            long rows = history.path("totalElements").asLong();
            for (YearMonth month = YearMonth.of(2024, 9); !month.isAfter(YearMonth.of(2026, 8)); month = month.plusMonths(1)) {
                var page = request("GET", bp + "/data-sources/" + source + "/held-card-transactions?from=" + month.atDay(1) + "&to=" + month.atEndOfMonth(), null, 200);
                assertThat(page.path("totalElements").asLong()).as("card has observations in " + month).isPositive();
            }
            syncSource(source);
            assertThat(request("GET", bp + "/data-sources/" + source + "/held-card-transactions", null, 200).path("totalElements").asLong()).isEqualTo(rows);
        }
        assertThat(jdbc.queryForObject("select count(*) from financial.provider_business_identity where business_id=?", Long.class, business)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=?", Long.class, business)).isEqualTo(cashRows);
        var csv = new StringBuilder("영업일자,결제수단,총매출금액,취소금액,환불금액,순매출금액,주문건수,영업여부\n");
        for (var row : seed.posRows()) csv.append(String.join(",", row.salesDate().toString(), row.paymentMethod(),
                Long.toString(row.grossSalesAmount()), Long.toString(row.cancelAmount()), Long.toString(row.refundAmount()),
                Long.toString(row.netSalesAmount()), Integer.toString(row.orderCount()), seed.calendar().isBusinessDay(row.salesDate()) ? "Y" : "N")).append('\n');
        var summary = json.valueToTree(Map.of("rows", seed.posRows().size(), "provenance", Map.of(
                "kind", "TEST_FIXTURE", "datasetVersion", cafeVersion, "manifestHash", seed.heldCards().manifestHash())));
        importPosCsv(csv.toString(), summary);
        var loan = request("POST", bp + "/data-sources", json.writeValueAsString(Map.of(
                "type", "LOAN", "provider", "MOCK", "adapterMode", "MOCK", "seedVersion", cafeVersion)),
                201, "Idempotency-Key", UUID.randomUUID().toString());
        syncSource(loan.path("dataSourceId").asString());
        assertThat(jdbc.queryForObject("select count(*) from financial.loan_account where business_id=?", Long.class, business)).isEqualTo(1);
        if (CAFE_AUTO_E2E) {
            String statements = Files.readString(Path.of(cafeDirectory).resolve("raw/settlements.json"));
            var statementSummary = json.valueToTree(Map.of("rows", json.readTree(statements).path("rows").size(),
                    "provenance", summary.path("provenance")));
            importSourceFile(statements, statementSummary, "DELIVERY_SETTLEMENT", "SEED_DOCUMENTED_V1", "settlements.json", "application/json");
            verifyCafeAutomaticBaseline(balance);
            return;
        }
        // Collection only stores/normalizes. The user's first analysis runs detection/classification.
        assertThat(request("GET", scope + "/recurring-candidates?status=DETECTED", null, 200).path("content").isEmpty()).isTrue();
        buildSeedTwin("INITIAL");
        // This isolated acceptance case uses explicit costs below instead of inferred recurring amounts.
        // Exercise the user's public exclusion path, never rewrite needs_review/readiness in SQL.
        int reviewed = 0;
        for (int page = 0; page < 20; page++) {
            var pending = request("GET", scope + "/recurring-candidates?status=DETECTED&size=100", null, 200).path("content");
            if (pending.isEmpty()) break;
            for (var candidate : pending) {
                request("PATCH", scope + "/recurring-candidates/" + candidate.path("candidateId").asString(), "{\"status\":\"EXCLUDED\"}", 200);
                reviewed++;
            }
        }
        assertThat(reviewed).as("real normalization/detection produces reviewable candidates").isPositive();
        assertThat(request("GET", scope + "/recurring-candidates?status=DETECTED", null, 200).path("content").isEmpty()).isTrue();
        long before = buildSeedTwin("USER_CONFIRMATION");
        assertThat(request("GET", scope + "/twins/current", null, 200).path("currentCash").asLong()).isEqualTo(balance);
        // Public Twin view intentionally omits debtSchedule; verify the frozen Financial snapshot.
        assertThat(jdbc.queryForObject("select debt_balance from financial.financial_twin_version v join financial.financial_twin t using(financial_twin_id) where t.business_id=? and t.store_id=? and v.version_no=?",
                Long.class, business, store, before)).isEqualTo(28987151L);
        assertThat(jdbc.queryForObject("select jsonb_array_length(debt_snapshot) from financial.financial_twin_version v join financial.financial_twin t using(financial_twin_id) where t.business_id=? and t.store_id=? and v.version_no=?",
                Integer.class, business, store, before)).isEqualTo(1);
        var initial = request("GET", scope + "/baseline?twinVersion=" + before + "&include=monthly,daily", null, 200);
        var month = YearMonth.from(heldCardAsOf);
        var assumptions = new LinkedHashMap<String, Object>();
        assumptions.put("schemaVersion", 1); assumptions.put("effectiveFrom", month.atDay(1).toString());
        assumptions.put("effectiveTo", month.plusMonths(11).atEndOfMonth().toString());
        assumptions.put("revenue", Map.of("sourceScope", "POS_ONLY", "acceptedPartialHistory", true, "seasonality", Map.of(),
                "confirmedClosedDates", List.of(), "currentDay", Map.of("date", heldCardAsOf.toString(), "remainingRevenue", 0)));
        var payments = new ArrayList<Map<String, Object>>();
        int i = 0;
        for (var evidence : initial.path("forecastBasis").path("heldCardEvidence")) {
            assertThat(evidence.path("provenance").asString()).isEqualTo("TEST_FIXTURE");
            assertThat(evidence.path("datasetVersion").asString()).isEqualTo(cafeVersion);
            if (json.treeToValue(evidence, com.ssafy.apseogage.financial.twin.domain.HeldCardEvidence.class).usable())
                payments.add(Map.of("id", "card-" + i++, "category", "OTHER", "amount", evidence.path("amount").asLong(),
                        "dueDate", month.plusMonths(1).atDay(15).toString(), "state", "PENDING", "heldCardEvidenceKey", evidence.path("evidenceKey").asString(),
                        "heldCardPaymentTreatment", "ADDITIONAL_OBLIGATION"));
        }
        // Explicit cafe assumptions; no claim that these were inferred automatically.
        var costs = new ArrayList<Map<String, Object>>();
        for (var entry : Map.of("rent", 2400000L, "payroll", 4200000L, "utility", 420000L).entrySet()) {
            var cost = new LinkedHashMap<String, Object>();
            cost.put("id", entry.getKey()); cost.put("category", entry.getKey().toUpperCase(java.util.Locale.ROOT));
            cost.put("driver", "FIXED"); cost.put("amount", entry.getValue());
            cost.put("effectiveFrom", month.atDay(1).toString()); cost.put("effectiveTo", month.plusMonths(11).atEndOfMonth().toString());
            cost.put("paymentDay", 31); cost.put("paymentMonthOffset", 0); cost.put("currentMonthPayment", "PENDING");
            cost.put("cashTreatment", "SEPARATE_PAYMENT"); costs.add(cost);
        }
        var materials = new LinkedHashMap<String, Object>();
        materials.put("id", "materials"); materials.put("category", "MATERIAL_COST");
        materials.put("driver", "REVENUE"); materials.put("rate", new java.math.BigDecimal("0.30"));
        materials.put("effectiveFrom", month.atDay(1).toString()); materials.put("effectiveTo", month.plusMonths(11).atEndOfMonth().toString());
        materials.put("paymentDay", 31); materials.put("paymentMonthOffset", 0); materials.put("currentMonthPayment", "PENDING");
        materials.put("cashTreatment", "SEPARATE_PAYMENT"); costs.add(materials);
        for (int n = 0; n < 12; n++) payments.add(Map.of("id", "loan-" + n, "category", "LOAN", "amount", 950000,
                "dueDate", month.plusMonths(n).atEndOfMonth().toString(), "state", "PENDING"));
        assumptions.put("costs", costs);
        assumptions.put("receipts", List.of(Map.of("id", "receipts", "share", 1, "delayDays", 2, "feeRate", 0)));
        assumptions.put("otherPayments", payments); assumptions.put("taxReserveAmount", 0);
        assumptions.put("confirmations", Map.of("operatingCosts", "CONFIRMED", "receipts", "CONFIRMED", "debtPayments", "CONFIRMED", "taxPayments", "NONE",
                "otherPayments", payments.isEmpty() ? "NONE" : "CONFIRMED", "cashScope", "CONFIRMED", "reconciliation", "CONFIRMED"));
        var approved = request("PUT", scope + "/twins/current/assumptions", json.writeValueAsString(Map.of("userConfirmed", true, "baselineAssumptions", assumptions)),
                200, "If-Match", Long.toString(before), "Idempotency-Key", UUID.randomUUID().toString());
        long version = approved.path("twinVersion").asLong();
        String frozen = scope + "/baseline?twinVersion=" + version + "&include=monthly,daily";
        await().atMost(Duration.ofSeconds(120)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET", frozen, null, 200).path("calculation").path("status").asString()).isEqualTo("SUCCEEDED"));
        var result = request("GET", frozen, null, 200);
        assertThat(result.path("monthly").size()).isEqualTo(12);
        assertThat(result.path("forecastBasis").path("dataProvenance").path("testDataBased").asBoolean()).isTrue();
        assertThat(result.path("forecastBasis").path("dataProvenance").toString()).contains(cafeVersion, "TEST_FIXTURE");
        syncSource(sources.getFirst());
        assertThat(request("GET", frozen, null, 200)).isEqualTo(result);
        assertThat(jdbc.queryForObject("select sum(current_balance) from financial.financial_account where business_id=?", Long.class, business)).isEqualTo(balance);
        System.out.println("CAFE_SEED_E2E_VERIFIED historyMonths=24 cards=2 forecastMonths=12 noExternalMembership=true");
    }

    private void verifyCafeAutomaticBaseline(long expectedCash) throws Exception {
        long version=buildSeedTwin("INITIAL");
        String path=scope+"/baseline?twinVersion="+version+"&include=monthly,daily";
        var first=request("GET",path,null,200);
        // Schema version is an internal frozen-input contract, not a public DTO field.
        assertThat(jdbc.queryForObject("""
                select b.schema_version from financial.financial_twin_baseline b
                join financial.financial_twin_version v on v.twin_version_id=b.twin_version_id
                join financial.financial_twin t on t.financial_twin_id=v.financial_twin_id
                where t.business_id=? and t.store_id=? and v.version_no=?
                """, Integer.class, business, store, version)).isEqualTo(3);
        assertThat(first.path("assumptions").isNull() || first.path("assumptions").isMissingNode()).isTrue();
        assertThat(first.path("estimationProvenance").path("origin").asString()).isEqualTo("SYSTEM_ESTIMATED");
        if (!first.path("readiness").path("monthly").asBoolean()) printCafeCardAdmissionDiagnostic(first);
        assertThat(first.path("readiness").path("monthly").asBoolean())
                .as("automatic readiness: %s",first.path("readiness")).isTrue();
        await().atMost(Duration.ofSeconds(120)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET",path,null,200).path("calculation").path("status").asString()).isEqualTo("SUCCEEDED"));
        var result=request("GET",path,null,200);
        assertThat(result.path("simulationReady").asBoolean()).isTrue();
        assertThat(result.path("monthly").size()).isEqualTo(12);
        assertThat(result.path("forecastBasis").path("dataProvenance").path("testDataBased").asBoolean()).isTrue();
        var twin=request("GET",scope+"/twins/"+version,null,200);
        assertThat(twin.path("currentCash").asLong()).isEqualTo(expectedCash);
        assertThat(twin.path("simulationReady").asBoolean()).isTrue();
        assertThat(request("GET",path,null,200)).isEqualTo(result);
        verifyAutomaticMaterialAndCardTiming(version,result);
        verifyAutomaticBaselineCardPreview(version, result);
        System.out.println("CAFE_AUTO_BASELINE_VERIFIED inputVersion=3 approvalWrites=0 months=12 twinVersion="+version);
    }

    private void verifyAutomaticBaselineCardPreview(long twinVersion, JsonNode baseline) throws Exception {
        var scenario = request("POST", scope + "/scenarios", json.writeValueAsString(Map.of(
                "name", "합성 카페 자동 예상 비교", "horizonMonths", 12, "baseTwinVersion", twinVersion)),
                201, "Idempotency-Key", UUID.randomUUID().toString());
        String scenarioPath = scope + "/scenarios/" + scenario.path("scenarioId").asString();
        String executionMonth = baseline.path("monthly").get(1).path("month").asString();
        String cardBody = """
                {
                  "kind":"DECISION", "actionType":"MARKETING_CAMPAIGN", "title":"합성 카페 일회성 광고",
                  "effects":[{
                    "effectRole":"DIRECT", "effectType":"ONE_TIME_EXPENSE", "enabled":true,
                    "inputMode":"DIRECT", "value":300000, "valueUnit":"KRW",
                    "direction":"INCREASE", "valueOperation":"DELTA", "rateBasis":null,
                    "scope":{"type":"STORE","referenceKey":null}, "changeCause":"COST_CHANGE",
                    "costLink":{"driver":"FIXED"}, "periodAnchor":"EACH_EXECUTION",
                    "startOffsetMonths":0, "durationMonths":1, "recurrence":"NONE",
                    "paymentTerms":{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0},
                    "source":"USER_INPUT", "confirmedByUser":true
                  }],
                  "scheduleMode":"USER_SELECTED", "executionMonths":["%s"],
                  "allowedMonths":[], "runDurationMonths":1, "locked":false
                }
                """.formatted(executionMonth);
        var card = request("POST", scenarioPath + "/cards", cardBody, 201,
                "Idempotency-Key", UUID.randomUUID().toString(),
                "If-Match", "\"" + scenario.path("scenarioVersion").asLong() + "\"");
        var preview = request("POST", scenarioPath + "/preview", json.writeValueAsString(Map.of(
                "inputVersion", 1, "scenarioVersion", card.path("scenarioVersion").asLong(),
                "twinVersion", twinVersion)), 200);
        assertThat(preview.path("previewStatus").asString()).isEqualTo("READY");
        assertThat(preview.path("twinVersion").asLong()).isEqualTo(twinVersion);
        assertThat(preview.path("monthly").size()).isEqualTo(12);
        assertThat(preview.path("diffFromBaseline").path("endingBalance").asLong()).isEqualTo(-300000);
        assertAutomaticMonthDeltas(preview.path("monthly"),baseline,new long[]{0,-300000,0,0,0,0,0,0,0,0,0,0});
        String cardPath=scenarioPath+"/cards/"+card.path("cardId").asString();
        String movedMonth=baseline.path("monthly").get(2).path("month").asString();
        var moved=request("PATCH",cardPath,json.writeValueAsString(Map.of("executionMonths",List.of(movedMonth))),200,
                "If-Match",Long.toString(card.path("scenarioVersion").asLong()));
        var movedPreview=automaticPreview(scenarioPath,twinVersion,moved.path("scenarioVersion").asLong());
        assertAutomaticMonthDeltas(movedPreview.path("monthly"),baseline,new long[]{0,0,-300000,0,0,0,0,0,0,0,0,0});

        // Supported aggregate USER_ESTIMATE: revenue +10% and a separately confirmed 90,000 extra purchase.
        // This is not automatic costLink inference. The purchase is paid 45,000 in each of the next two months.
        var direct=json.readTree(cardBody).path("effects").get(0);
        var extra=(tools.jackson.databind.node.ObjectNode)direct.deepCopy();
        extra.put("value",90000).put("changeCause","USER_ESTIMATE");
        extra.putObject("paymentTerms").put("mode","INSTALLMENT").put("installmentMonths",3).put("upfrontRate",0);
        var revenueEffect=json.readTree("""
                {"effectRole":"BUTTERFLY","effectType":"REVENUE_RATE_CHANGE","enabled":true,"inputMode":"DIRECT",
                 "value":0.1,"valueUnit":"RATE","direction":"INCREASE","valueOperation":"DELTA",
                 "rateBasis":"BASELINE_REVENUE","scope":{"type":"STORE"},"changeCause":"USER_ESTIMATE",
                 "periodAnchor":"FIRST_EXECUTION","startOffsetMonths":0,"durationMonths":1,"recurrence":"NONE",
                 "source":"USER_INPUT","confirmedByUser":true}
                """);
        var withEffects=request("PATCH",cardPath,json.writeValueAsString(Map.of("effects",List.of(direct,revenueEffect,extra))),200,
                "If-Match",Long.toString(moved.path("scenarioVersion").asLong()));
        long scenarioVersion=withEffects.path("scenarioVersion").asLong();
        var expected=new long[]{0,0,-300000, -45000,-45000,0,0,0,0,0,0,0};
        expected[2]+=new java.math.BigDecimal(baseline.path("monthly").get(2).path("revenue").asString())
                .multiply(new java.math.BigDecimal("0.10")).setScale(0,java.math.RoundingMode.HALF_UP).longValueExact();
        var finalPreview=automaticPreview(scenarioPath,twinVersion,scenarioVersion);
        assertAutomaticMonthDeltas(finalPreview.path("monthly"),baseline,expected);
        var accepted=request("POST",scenarioPath+"/simulations",json.writeValueAsString(Map.of("scenarioVersion",scenarioVersion,
                "twinVersion",twinVersion,"horizonMonths",12)),202,"Idempotency-Key",UUID.randomUUID().toString());
        String resultId=awaitResult(accepted.path("jobId").asString());
        var executed=request("GET",scope+"/simulation-results/"+resultId,null,200);
        assertThat(executed.path("basis").path("twinVersion").asLong()).isEqualTo(twinVersion);
        assertThat(executed.path("basis").path("scenarioVersion").asLong()).isEqualTo(scenarioVersion);
        assertAutomaticMonthDeltas(executed.path("scenarioMonthly"),baseline,expected);
        assertThat(executed.path("summary").path("endingBalance").asLong())
                .isEqualTo(finalPreview.path("monthly").get(11).path("endingBalance").asLong());
        // A decision card is confirmed by this test, not the automatically estimated baseline assumptions.
        assertThat(request("GET", scope + "/baseline?twinVersion=" + twinVersion + "&include=monthly,daily", null, 200))
                .isEqualTo(baseline);
        System.out.println("CAFE_AUTO_CARD_EXECUTION_VERIFIED executionMonth="+movedMonth+" fixedExpense=300000 explicitExtraCost=90000 delayedPayments=45000,45000 normalAsyncSIM=SUCCEEDED immutableBaseline=true");
    }

    private JsonNode automaticPreview(String scenarioPath,long twinVersion,long scenarioVersion) throws Exception {
        var preview=request("POST",scenarioPath+"/preview",json.writeValueAsString(Map.of("inputVersion",scenarioVersion,
                "scenarioVersion",scenarioVersion,"twinVersion",twinVersion)),200);
        assertThat(preview.path("previewStatus").asString()).isEqualTo("READY");return preview;
    }
    private static void assertAutomaticMonthDeltas(JsonNode actual,JsonNode baseline,long[] changes) {
        assertThat(actual.size()).isEqualTo(12);long accumulated=0;
        for(int i=0;i<12;i++) {
            accumulated+=changes[i];
            assertThat(actual.get(i).path("month").asString()).isEqualTo(baseline.path("monthly").get(i).path("month").asString());
            assertThat(actual.get(i).path("endingBalance").asLong()).as("month %s cumulative delta",i)
                    .isEqualTo(baseline.path("monthly").get(i).path("endingBalance").asLong()+accumulated);
        }
    }
    private void verifyAutomaticMaterialAndCardTiming(long version,JsonNode baseline) throws Exception {
        var fixture=com.ssafy.apseogage.financial.integration.infrastructure.seed.SeedFixtureLoader.fromDirectory(Path.of(cafeDirectory),cafeVersion);
        var ledger=json.readTree(fixture.businessEvidence().document()).path("sourceLedger");
        var month=YearMonth.parse(baseline.path("monthly").get(0).path("month").asString());
        var start=month.minusMonths(3).atDay(1);var through=month.atDay(1).minusDays(1);
        long sales=0;var materials=new java.util.TreeMap<String,Long>();
        for(var row:ledger.path("pos")) {
            var date=LocalDate.parse(row.path("salesDate").asString());
            if(!date.isBefore(start) && !date.isAfter(through))sales+=row.path("netSalesAmount").asLong();
        }
        for(var row:ledger.path("cardTransactions")) {
            var date=LocalDate.parse(row.path("date").asString());
            if(!date.isBefore(start) && !date.isAfter(through) && "APPROVED".equals(row.path("status").asString())
                    && !row.path("oneTime").asBoolean() && java.util.Set.of("원두","우유","시럽","포장재","MATERIAL_COST").contains(row.path("categoryName").asString()))
                materials.merge(row.path("cardRef").asString(),row.path("amount").asLong(),Math::addExact);
        }
        assertThat(sales).isPositive();assertThat(materials).isNotEmpty();
        var expectedRates=new ArrayList<java.math.BigDecimal>();
        for(long amount:materials.values())expectedRates.add(java.math.BigDecimal.valueOf(amount)
                .divide(java.math.BigDecimal.valueOf(sales),18,java.math.RoundingMode.HALF_UP).stripTrailingZeros());
        var actualRates=new ArrayList<java.math.BigDecimal>();
        for(var cost:baseline.path("estimatedAssumptions").path("costs"))if("MATERIAL_COST".equals(cost.path("category").asString())
                && cost.path("effectiveFrom").asString().equals(month.atDay(1).toString()))
            actualRates.add(new java.math.BigDecimal(cost.path("rate").asString()).stripTrailingZeros());
        assertThat(actualRates).containsExactlyInAnyOrderElementsOf(expectedRates);
        var frozen=json.readTree(jdbc.queryForObject("""
                select b.input_snapshot::text from financial.financial_twin_baseline b
                join financial.financial_twin_version v using(twin_version_id)
                join financial.financial_twin t using(financial_twin_id)
                where t.business_id=? and t.store_id=? and v.version_no=?
                """,String.class,business,store,version)).path("estimatedBaseline").path("futureCash");
        var byKey=new HashMap<String,JsonNode>();frozen.forEach(row->byKey.put(row.path("sourceKey").asString(),row));
        for(var bill:ledger.path("cardBills")) {
            String key="card-bill:"+bill.path("sourceRecordId").asString();
            if("PAID".equals(bill.path("status").asString()))assertThat(byKey).doesNotContainKey(key);
            else if(!LocalDate.parse(bill.path("billingDate").asString()).isAfter(heldCardAsOf)) {
                assertThat(byKey).containsKey(key);
                assertThat(byKey.get(key).path("amount").asLong()).isEqualTo(bill.path("totalAmount").asLong());
                assertThat(byKey.get(key).path("dueDate").asString()).isEqualTo(bill.path("scheduledPaymentDate").asString());
            }
        }
        int datedCardPayments=0;
        for(var row:frozen)if(row.path("sourceKey").asString().startsWith("card-unbilled:")) {
            var parts=row.path("sourceKey").asString().split(":");
            var due=YearMonth.parse(parts[2]).plusMonths(1).atDay(parts[1].equals("materials")?12:15);
            while(due.getDayOfWeek()==java.time.DayOfWeek.SATURDAY || due.getDayOfWeek()==java.time.DayOfWeek.SUNDAY)due=due.plusDays(1);
            assertThat(row.path("dueDate").asString()).isEqualTo(due.toString());datedCardPayments++;
        }
        assertThat(datedCardPayments).isGreaterThanOrEqualTo(12);
        System.out.println("CAFE_AUTO_MATERIAL_TIMING_VERIFIED sourceRevenue="+sales+" sourceMaterialPurchases="+materials+" materialRates="+actualRates+" datedCardPayments="+datedCardPayments);
    }

    private JsonNode readStoredBaselineResult(long version) {
        return json.readTree(jdbc.queryForObject("select result_json::text from simulation.baseline_calculation where business_id=? and store_id=? and twin_version=?",
                String.class, business, store, version));
    }
    private static void assertNoProviderSecrets(String text) {
        // Boolean assertions deliberately avoid echoing the inspected DB/log/HTTP text on failure.
        for (String forbidden : List.of("1234567890123456", "synthetic-user-key", "\"cvc\"", "\"userKey\""))
            assertThat(text.contains(forbidden)).as("Provider credential leaked beyond adapter boundary").isFalse();
    }

    /** Read-only failure evidence: synthetic identities, statuses, bounds and counts; no credentials. */
    private void printCafeCardAdmissionDiagnostic(tools.jackson.databind.JsonNode response) throws Exception {
        var capturedAt=OffsetDateTime.parse(response.path("asOf").asString()).toInstant();
        var read=new com.ssafy.apseogage.financial.twin.infrastructure.BaselineEvidenceReader(
                org.springframework.jdbc.core.simple.JdbcClient.create(jdbc.getDataSource()))
                .read(new com.ssafy.apseogage.financial.twin.domain.TwinScope(business,store),capturedAt);
        System.out.println("CAFE_CARD_ADMISSION " + json.writeValueAsString(Map.of(
                "asOf",capturedAt.toString(),"from",String.valueOf(read.observationFrom()),"through",String.valueOf(read.observationThrough()),
                "cardComplete",read.cardComplete(),"purchases",read.purchases().size(),"bills",read.cardBills().size(),"blockers",read.blockers())));
        var sources=jdbc.queryForList("""
                select d.public_id,d.connection_status,d.seed_version,d.connected_at::text,d.last_success_at::text,
                  j.sync_job_id,j.status,j.attempt_no,(j.worker_id is not null) worker_present,j.started_at::text,j.completed_at::text,
                  j.requested_at::text,j.updated_at::text,j.range_start_at::text,j.range_end_at::text,j.failed_count,j.processed_count,
                  d.last_success_at=j.completed_at completion_matches,j.started_at>=d.connected_at started_after_connection,
                  l.manifest_hash=(select b.manifest_hash from financial.baseline_source_document b
                    where b.business_id=d.business_id and b.store_id=d.store_id order by b.observed_at limit 1) manifest_matches,
                  (select count(*) from financial.held_card_transaction t where t.data_source_id=d.data_source_id) transactions,
                  (select count(*) from financial.held_card_bill b where b.data_source_id=d.data_source_id) bills,
                  (select jsonb_agg(summary) from (
                    select s->>'externalAccountId' kind,count(*) slices,min(s->>'requestedFrom') from_date,max(s->>'requestedTo') through_date,
                      sum((s->>'receivedCount')::bigint) received,sum((s->>'declaredCount')::bigint) declared,
                      bool_and((s->>'complete')::boolean) complete,s->'failure' failure
                    from jsonb_array_elements(j.stage_progress->'slices') s group by s->>'externalAccountId',s->'failure'
                  ) summary)::text slice_summary
                from financial.data_source d join financial.held_card_link l using(data_source_id)
                left join lateral(select x.* from financial.sync_job x where x.data_source_id=d.data_source_id
                  order by x.requested_at desc,x.sync_job_id desc limit 1) j on true
                where d.business_id=? and d.store_id=? and d.source_type='HELD_CARD' order by d.data_source_id
                """,business,store);
        System.out.println("CAFE_CARD_SOURCES " + json.writeValueAsString(sources));
    }

    private void syncSource(String source) throws Exception {
        String path = "/api/v1/businesses/" + businessPublic + "/sync-jobs";
        var accepted = request("POST", path, json.writeValueAsString(Map.of("syncType", "INITIAL", "dataSourceIds", List.of(source))),
                202, "Idempotency-Key", UUID.randomUUID().toString());
        String job = path + "/" + accepted.path("jobId").asString();
        await().atMost(Duration.ofSeconds(120)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET", job, null, 200).path("status").asString()).isEqualTo("SUCCEEDED"));
    }

    private JsonNode importGeneratedPos(LocalDate today) throws Exception {
        Path fixtureDir = Files.createTempDirectory(output, "pos-fixture-");
        var builder = new ProcessBuilder("node", posGeneratorScript().toString(), "--as-of-date", today.toString(),
                "--version", "held-card-e2e-v1", "--seed", "42", "--output-dir", fixtureDir.toString());
        var inherited = new HashMap<>(builder.environment()); builder.environment().clear();
        for (String name : List.of("SystemRoot", "WINDIR", "TEMP", "TMP", "PATH"))
            if (inherited.containsKey(name)) builder.environment().put(name, inherited.get(name));
        builder.redirectErrorStream(true).redirectOutput(fixtureDir.resolve("generator-summary.json").toFile());
        var generator = builder.start();
        try {
            assertThat(generator.waitFor(30, TimeUnit.SECONDS)).as("POS generator timeout").isTrue();
            assertThat(generator.exitValue()).as("POS generator exit").isZero();
        } finally { if (generator.isAlive()) generator.destroyForcibly(); }
        var summary = json.readTree(Files.readString(fixtureDir.resolve("generator-summary.json")));
        return importPosCsv(Files.readString(fixtureDir.resolve("pos-fixture.csv")), summary);
    }
    private JsonNode importPosCsv(String csv, JsonNode summary) throws Exception {
        return importSourceFile(csv,summary,"POS_STANDARD","POS_STANDARD","pos-fixture.csv","text/csv");
    }
    private JsonNode importSourceFile(String contents,JsonNode summary,String importType,String platform,String filename,String contentType) throws Exception {
        String boundary = "held-card-" + UUID.randomUUID();
        String body = multipartField(boundary, "importType", importType)
                + multipartField(boundary, "platform", platform)
                + multipartField(boundary, "provenance", summary.path("provenance").toString())
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\nContent-Type: " + contentType + "\r\n\r\n"
                + contents + "\r\n--" + boundary + "--\r\n";
        var response = http.send(HttpRequest.newBuilder(URI.create(base("gateway-api") + scope + "/imports/validate"))
                .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s validation HTTP: %s",platform,response.body()).isEqualTo(200);
        var validation = json.readTree(response.body());
        assertThat(validation.path("errorRows").asInt()).isZero();
        assertThat(validation.path("validRows").asInt()).isEqualTo(summary.path("rows").asInt());
        assertThat(validation.path("provenance")).isEqualTo(summary.path("provenance"));
        var accepted = request("POST", scope + "/imports", json.writeValueAsString(Map.of("validationId", validation.path("validationId").asString(), "errorRowPolicy", "ABORT_ALL")),
                202, "Idempotency-Key", UUID.randomUUID().toString());
        String importId = awaitResult(accepted.path("jobId").asString());
        var imported = request("GET", scope + "/imports/" + importId, null, 200);
        assertThat(imported.path("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(imported.path("appliedRows").asInt()).isEqualTo(summary.path("rows").asInt());
        assertThat(imported.path("provenance")).isEqualTo(summary.path("provenance"));
        return summary;
    }
    static Path posGeneratorScript() throws java.io.IOException {
        // Node canonicalizes import.meta.url; match it when Gradle runs through a Windows junction.
        return Path.of(System.getProperty("baseline.e2e.posGenerator")).toRealPath();
    }
    private static String multipartField(String boundary, String name, String value) {
        return "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n";
    }
    private String storageEndpoint() { return "http://127.0.0.1:" + importStorage.getMappedPort(9000); }

    // S15P21A308-450 / TX-01~05: only source/job acceptance is a fixture because public SYNC is absent.
    // The production scheduler, adapter, normalization and persistence perform the entire ingestion.
    private void ingestSeed() {
        long source = jdbc.queryForObject("""
                insert into financial.data_source(business_id,store_id,source_type,connection_status,is_mock,public_id,
                  provides_item_level_sales,provider,created_at,updated_at)
                values(?,?,'BANK_ACCOUNT','CONNECTED',true,?,false,'MOCK',now(),now()) returning data_source_id
                """, Long.class,business,store,"ds_"+com.github.f4b6a3.ulid.UlidCreator.getUlid());
        String job="job_"+com.github.f4b6a3.ulid.UlidCreator.getUlid();
        jdbc.update("""
                insert into financial.sync_job(business_id,store_id,data_source_id,public_id,job_type,trigger_type,status,
                  operation_scope,range_start_at,range_end_at,processed_count,created_count,duplicate_count,failed_count,
                  retry_count,max_retries,requested_at,created_at,updated_at)
                values(?,?,?,?,'INITIAL_SYNC','USER','QUEUED','SEED_ACCEPTANCE',
                  '2025-09-01 00:00:00+09','2026-09-01 00:00:00+09',0,0,0,0,0,3,now(),now(),now())
                """,business,store,source,job);
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("select status from financial.sync_job where public_id=?",String.class,job)).isEqualTo("SUCCEEDED"));
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=?",Long.class,business)).isEqualTo(226);
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=? and counterparty_name_normalized=?",
                Long.class,business,"합성 식자재 A")).isEqualTo(23);
    }

    private long buildSeedTwin(String reason) throws Exception {
        var accepted=request("POST",scope+"/twins","{\"reason\":\""+reason+"\"}",202,"Idempotency-Key",UUID.randomUUID().toString());
        String job="/api/v1/businesses/"+businessPublic+"/jobs/"+accepted.path("jobId").asString();
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET",job,null,200).path("status").asString()).isEqualTo("SUCCEEDED"));
        return request("GET",scope+"/twins/current",null,200).path("twinVersion").asLong();
    }

    private void verifySeedPublicChain() throws Exception {
        String owner=token; token=null;
        request("GET",scope+"/transactions",null,401); token=owner;
        var list=request("GET",scope+"/transactions?size=100&from=2025-09-01&to=2026-08-31",null,200);
        assertThat(list.path("page").path("totalElements").asLong()).isEqualTo(226);
        long beforeVersion=buildSeedTwin("INITIAL");
        assertThat(beforeVersion).isPositive();
        String oldPath=scope+"/twins/"+beforeVersion+"/months/2026-08";
        var frozen=request("GET",oldPath,null,200);
        var oldBaseline=request("GET",scope+"/baseline?twinVersion="+beforeVersion+"&include=monthly,daily",null,200);
        String transaction=jdbc.queryForObject("select public_id from financial.cash_flow_event where business_id=? and counterparty_name_normalized=? order by occurred_at limit 1",
                String.class,business,"합성 식자재 A");
        var preview=request("GET",scope+"/transactions/"+transaction+"/classification-scope?applyScope=SAME_MERCHANT",null,200);
        assertThat(preview.path("affectedTransactionCount").asLong()).isEqualTo(23);
        var changed=request("PATCH",scope+"/transactions/"+transaction,
                json.writeValueAsString(Map.of("excluded",true,"excludeReason","PERSONAL","applyScope","SAME_MERCHANT","scopeToken",preview.path("scopeToken").asString())),200);
        assertThat(changed.path("affectedTransactionCount").asLong()).isEqualTo(23);
        assertThat(request("GET",scope+"/transactions?size=100&from=2025-09-01&to=2026-08-31",null,200).path("page").path("totalElements").asLong()).isEqualTo(203);
        long afterVersion=buildSeedTwin("CLASSIFICATION_CHANGED");
        assertThat(afterVersion).isGreaterThan(beforeVersion);
        var updated=request("GET",scope+"/twins/"+afterVersion+"/months/2026-08",null,200);
        assertThat(updated.path("summary").path("cashOut").asLong()).isEqualTo(frozen.path("summary").path("cashOut").asLong()-8198400);
        assertThat(request("GET",oldPath,null,200)).isEqualTo(frozen);
        assertThat(request("GET",scope+"/baseline?twinVersion="+beforeVersion+"&include=monthly,daily",null,200)).isEqualTo(oldBaseline);
        String rule=changed.path("createdRule").path("ruleId").asString();
        var reverted=request("DELETE",scope+"/classification-rules/"+rule,null,200);
        assertThat(reverted.path("revertedCount").asLong()).isEqualTo(23);
        assertThat(request("GET",scope+"/transactions?size=100&from=2025-09-01&to=2026-08-31",null,200).path("page").path("totalElements").asLong()).isEqualTo(226);
        assertThat(request("GET",scope+"/twins/"+afterVersion+"/months/2026-08",null,200)).isEqualTo(updated);
        var again=request("GET",scope+"/transactions/"+transaction+"/classification-scope?applyScope=SAME_MERCHANT",null,200);
        var classified=request("PATCH",scope+"/transactions/"+transaction,
                json.writeValueAsString(Map.of("category","MATERIAL_COST","applyScope","SAME_MERCHANT","scopeToken",again.path("scopeToken").asString())),200);
        assertThat(classified.path("affectedTransactionCount").asLong()).isEqualTo(23);
        assertThat(request("GET",scope+"/classification-rules",null,200).path("content").size()).isPositive();
        request("PATCH",scope+"/transactions/"+transaction,"{\"category\":\"TAX_ETC\",\"applyScope\":\"THIS_ONLY\"}",200);
        request("PATCH",scope+"/transactions/"+transaction,
                json.writeValueAsString(Map.of("category","MATERIAL_COST","applyScope","SAME_MERCHANT","scopeToken",again.path("scopeToken").asString())),409);
        var selective=request("DELETE",scope+"/classification-rules/"+classified.path("createdRule").path("ruleId").asString(),null,200);
        assertThat(selective.path("revertedCount").asLong()).isEqualTo(22);
        assertThat(selective.path("skippedCount").asLong()).isEqualTo(1);
        String unnamed=jdbc.queryForObject("select public_id from financial.cash_flow_event where business_id=? and counterparty_name_normalized is null order by occurred_at limit 1",String.class,business);
        assertThat(request("GET",scope+"/transactions/"+unnamed+"/classification-scope?applyScope=SAME_MERCHANT",null,200)
                .path("appliedScope").asString()).isEqualTo("THIS_ONLY");
        System.out.println("SEED_PUBLIC_E2E_VERIFIED transactions=226 bulk=23 excluded=203 reverted=23 oldTwin="+beforeVersion+" newTwin="+afterVersion);
    }

    private void verifyPublicChain() throws Exception {
        String owner = token; token = null;
        request("GET", scope + "/twins/current", null, 401); token = owner;
        request("GET", scope.replace(STORE_PUBLIC, "str_" + com.github.f4b6a3.ulid.UlidCreator.getUlid()) + "/twins/current", null, 404);
        var acceptance = request("POST", scope + "/twins", "{\"reason\":\"INITIAL\"}", 202, "Idempotency-Key", UUID.randomUUID().toString());
        String job = "/api/v1/businesses/" + businessPublic + "/jobs/" + acceptance.path("jobId").asString();
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET", job, null, 200).path("status").asString()).isEqualTo("SUCCEEDED"));
        var partial = request("GET", scope + "/baseline?include=monthly,daily", null, 200);
        assertThat(partial.path("simulationReady").asBoolean()).isFalse();
        assertThat(partial.path("availability").asString()).isEqualTo("INCOMPLETE");
        LocalDate today = OffsetDateTime.parse(partial.path("asOf").asString()).atZoneSameInstant(KST).toLocalDate();
        YearMonth month = YearMonth.from(today);
        // Default baseline acceptance exercises TX-07 and its frozen schema-2 engine input.
        // The other modes retain their original financial fixtures and expected balances.
        List<String> plannedIds = CORE_E2E ? List.of() : createPlannedCashForBaseline(today);
        String body = """
                {"userConfirmed":true,"baselineAssumptions":{"schemaVersion":1,"effectiveFrom":"%s","effectiveTo":"%s",
                "revenue":{"sourceScope":"POS_ONLY","acceptedPartialHistory":true,"monthlyGrowthRate":null,"seasonality":{},
                  "confirmedClosedDates":[],"currentDay":{"date":"%s","remainingRevenue":0}},
                "costs":[{"id":"rent","category":"RENT","driver":"FIXED","amount":2000,"rate":null,"effectiveFrom":"%s","effectiveTo":"%s",
                  "replacesRecurringPatternId":null,"paymentDay":31,"paymentMonthOffset":0,"currentMonthPayment":"PENDING","cashTreatment":"SEPARATE_PAYMENT"}],
                "receipts":[{"id":"cash","share":1,"delayDays":0,"feeRate":0}],"otherPayments":[],
                "confirmations":{"operatingCosts":"CONFIRMED","receipts":"CONFIRMED","debtPayments":"NONE","taxPayments":"NONE",
                  "otherPayments":"NONE","cashScope":"CONFIRMED","reconciliation":"CONFIRMED"},"taxReserveAmount":123}}
                """.formatted(month.atDay(1),month.plusMonths(11).atEndOfMonth(),today,month.atDay(1),month.plusMonths(11).atEndOfMonth());
        if (!CORE_E2E) {
            var approval = (tools.jackson.databind.node.ObjectNode) json.readTree(body);
            var assumptions = (tools.jackson.databind.node.ObjectNode) approval.path("baselineAssumptions");
            var payments = assumptions.putArray("otherPayments");
            for (int i = 0; i < 2; i++) {
                String date = month.plusMonths(i).atEndOfMonth().toString();
                var payment = payments.addObject();
                payment.put("id", "planned-out-" + i).put("category", "OTHER").put("amount", 400)
                        .put("dueDate", date).put("state", "PENDING")
                        .put("replacesSourceKey", plannedIds.get(2) + ":" + date);
            }
            ((tools.jackson.databind.node.ObjectNode) assumptions.path("confirmations")).put("otherPayments", "CONFIRMED");
            body = json.writeValueAsString(approval);
        }
        String key = UUID.randomUUID().toString();
        approvedAssumptionsBody = body;
        var saved = request("PUT", scope + "/twins/current/assumptions", body, 200, "If-Match", "1", "Idempotency-Key", key);
        assertThat(saved.path("twinVersion").asLong()).isEqualTo(2);
        assertThat(saved.path("calculation").path("status").asString()).isEqualTo("PENDING");
        assertThat(saved.path("readiness").path("monthly").asBoolean()).isTrue();
        String selected = scope + "/baseline?twinVersion=2&include=monthly,daily";
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET", selected, null, 200).path("calculation").path("status").asString()).isEqualTo("SUCCEEDED"));
        var completed = request("GET", selected, null, 200);
        assertThat(completed.path("simulationReady").asBoolean()).isTrue();
        assertThat(completed.path("availability").asString()).isEqualTo("INCOMPLETE");
        assertThat(completed.path("minimumReserveAmount").asLong()).isEqualTo(999);
        assertThat(completed.path("monthly").size()).isEqualTo(12);
        assertThat(completed.path("daily").size()).isEqualTo(30);
        long balance=10000;
        var storedResult = CORE_E2E ? null : readStoredBaselineResult(2);
        if (!CORE_E2E) {
            verifyFrozenPlannedCash(plannedIds, today);
            verifyPublicPlannedCash(plannedIds, today);
        }
        for (int i=0;i<12;i++) {
            var row=completed.path("monthly").get(i); YearMonth selectedMonth=month.plusMonths(i);
            long expectedIn=1000L*(i==0?month.lengthOfMonth()-today.getDayOfMonth():selectedMonth.lengthOfMonth());
            if (!CORE_E2E) expectedIn += (i == 0 ? 701 : 0) + (i < 3 ? 1300 : 0);
            long expectedOut = 2000 + (!CORE_E2E && i < 2 ? 400 : 0);
            balance += expectedIn-expectedOut;
            assertThat(row.path("cashIn").asLong()).isEqualTo(expectedIn);
            assertThat(row.path("cashOut").asLong()).isEqualTo(expectedOut);
            assertThat(row.path("endingBalance").asLong()).isEqualTo(balance);
            if (!CORE_E2E) {
                var executedMonth = storedResult.path("monthly").get(i);
                assertThat(executedMonth.path("cashIn").asLong()).isEqualTo(expectedIn);
                assertThat(executedMonth.path("cashOut").asLong()).isEqualTo(expectedOut);
                assertThat(executedMonth.path("endingBalance").asLong()).isEqualTo(balance);
            }
        }
        assertThat(completed.path("summary").path("endingBalance").asLong()).isEqualTo(balance);
        assertThat(jdbc.queryForObject("select count(*) from simulation.baseline_calculation where business_id=? and twin_version=2 and status='SUCCEEDED'",Long.class,business)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from financial.outbox_event where business_id=? and published_at is not null",Long.class,business)).isGreaterThanOrEqualTo(3);
        verifyMonthDetail(month.minusMonths(1));
        if (CORE_E2E) verifyPublicScenario(month); else verifyOneCard(month);
        // Later source/Auth mutations must not alter the old frozen baseline or replay response.
        request("GET", "/api/v1/businesses/" + businessPublic, null, 200);
        request("PATCH", "/api/v1/businesses/" + businessPublic, "{\"minimumReserveAmount\":2222}", 200,
                "If-Match", lastHeaders.firstValue("ETag").orElseThrow());
        jdbc.update("update financial.financial_account set current_balance=900000 where business_id=?",business);
        if (!CORE_E2E) {
            request("PATCH", scope + "/planned-cashflows/" + plannedIds.getFirst(),
                    "{\"direction\":\"IN\",\"amount\":9999,\"plannedAt\":\"" + today + "\"}", 200);
            verifyFrozenPlannedCash(plannedIds, today);
            assertThat(readStoredBaselineResult(2)).isEqualTo(storedResult);
        }
        assertThat(request("PUT",scope+"/twins/current/assumptions",body,200,"If-Match","1","Idempotency-Key",key)).isEqualTo(saved);
        assertThat(request("GET",selected,null,200)).isEqualTo(completed);
        request("PUT",scope+"/twins/current/assumptions",body,409,"If-Match","1","Idempotency-Key",UUID.randomUUID().toString());
        jdbc.update("update financial.financial_account set current_balance=10000 where business_id=?",business);
        verifyCrossBusinessIsolation();
        for (String schema : List.of("core","financial","simulation"))
            System.out.println("BASELINE_E2E_SCHEMA " + schema + " tables=" + jdbc.queryForObject(
                    "select count(*) from information_schema.tables where table_schema=? and table_type='BASE TABLE' and table_name not like 'flyway_schema_history%'",Long.class,schema));
        System.out.println("BASELINE_E2E_VERIFIED version=2 asOf="+completed.path("asOf").asString()+" finalBalance="+balance);
    }

    private List<String> createPlannedCashForBaseline(LocalDate today) throws Exception {
        YearMonth month = YearMonth.from(today);
        String path = scope + "/planned-cashflows";
        String single = json.writeValueAsString(Map.of("direction", "IN", "amount", 701,
                "plannedAt", today.toString(), "description", "FE-005 single planned receipt"));
        String monthly = json.writeValueAsString(Map.of("direction", "IN", "amount", 1300,
                "plannedAt", month.atEndOfMonth().toString(), "description", "FE-005 monthly planned receipt",
                "recurrence", Map.of("frequency", "MONTHLY", "interval", 1, "dayOfMonth", 31,
                        "effectiveFrom", today.toString(), "effectiveTo", month.plusMonths(2).atEndOfMonth().toString(),
                        "invalidDayPolicy", "LAST_CALENDAR_DAY")));
        String monthlyOut = json.writeValueAsString(Map.of("direction", "OUT", "amount", 400,
                "plannedAt", month.atEndOfMonth().toString(), "description", "FE-005 replaced monthly payment",
                "recurrence", Map.of("frequency", "MONTHLY", "interval", 1, "dayOfMonth", 31,
                        "effectiveFrom", today.toString(), "effectiveTo", month.plusMonths(1).atEndOfMonth().toString(),
                        "invalidDayPolicy", "LAST_CALENDAR_DAY")));
        var ids = new ArrayList<String>();
        for (String body : List.of(single, monthly, monthlyOut)) {
            String key = UUID.randomUUID().toString();
            var created = request("POST", path, body, 201, "Idempotency-Key", key);
            String id = created.path("plannedId").asString();
            assertThat(id).startsWith("cfe_");
            assertThat(created.path("flowStatus").asString()).isEqualTo("PLANNED");
            // TX-07 replays retain the create status and the exact same public event.
            assertThat(request("POST", path, body, 201, "Idempotency-Key", key)).isEqualTo(created);
            assertThat(request("GET", path + "/" + id, null, 200)).isEqualTo(created);
            ids.add(id);
        }
        assertThat(ids).doesNotHaveDuplicates();
        assertThat(request("GET", path, null, 200).size()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event where business_id=? and store_id=? and flow_status='PLANNED'",
                Long.class, business, store)).isEqualTo(3);
        return List.copyOf(ids);
    }

    private void verifyFrozenPlannedCash(List<String> ids, LocalDate today) {
        var futureCash = json.readTree(jdbc.queryForObject("""
                select b.input_snapshot #> '{approvedBaseline,futureCash}'
                from financial.financial_twin_baseline b
                join financial.financial_twin_version v on v.twin_version_id=b.twin_version_id
                join financial.financial_twin t on t.financial_twin_id=v.financial_twin_id
                where t.business_id=? and t.store_id=? and v.version_no=2 and b.schema_version=2
                """, String.class, business, store));
        var expected = new LinkedHashMap<String, Long>();
        expected.put(ids.getFirst(), 701L);
        for (int i = 0; i < 3; i++)
            expected.put(ids.get(1) + ":" + YearMonth.from(today).plusMonths(i).atEndOfMonth(), 1300L);
        for (int i = 0; i < 2; i++)
            expected.put(ids.get(2) + ":" + YearMonth.from(today).plusMonths(i).atEndOfMonth(), 400L);
        var actual = new LinkedHashMap<String, Long>();
        for (var cash : futureCash) {
            String sourceKey = cash.path("sourceKey").asString();
            if (!sourceKey.startsWith("cfe_")) continue;
            assertThat(actual).doesNotContainKey(sourceKey);
            assertThat(cash.path("direction").asString()).isEqualTo(sourceKey.startsWith(ids.get(2) + ":") ? "OUT" : "IN");
            String dueDate = sourceKey.equals(ids.getFirst()) ? today.toString() : sourceKey.substring(sourceKey.indexOf(':') + 1);
            assertThat(cash.path("dueDate").asString()).isEqualTo(dueDate);
            actual.put(sourceKey, cash.path("amount").asLong());
        }
        assertThat(actual).containsExactlyInAnyOrderEntriesOf(expected);
        System.out.println("PLANNED_CASH_E2E_FROZEN_VERIFIED twinVersion=2 single=701 monthlyIn=1300 monthlyOut=400 occurrences=6 net=3801");
    }

    private void verifyPublicPlannedCash(List<String> ids, LocalDate today) throws Exception {
        var expected = new LinkedHashMap<String, Long>();
        expected.put(ids.getFirst(), 701L);
        for (int i = 0; i < 3; i++)
            expected.put(ids.get(1) + ":" + YearMonth.from(today).plusMonths(i).atEndOfMonth(), 1300L);
        for (int i = 0; i < 2; i++)
            expected.put(ids.get(2) + ":" + YearMonth.from(today).plusMonths(i).atEndOfMonth(), 400L);
        for (String version : List.of("current", "2")) {
            var twin = request("GET", scope + "/twins/" + version, null, 200);
            assertThat(twin.path("twinVersion").asLong()).isEqualTo(2);
            var actual = new LinkedHashMap<String, Long>();
            for (var cash : twin.path("scheduledCashflows")) {
                String id = cash.path("scheduledCashflowId").asString();
                assertThat(actual).doesNotContainKey(id);
                String date = id.equals(ids.getFirst()) ? today.toString() : id.substring(id.indexOf(':') + 1);
                // AssumptionFields displays the ISO date prefix directly in its payment picker.
                assertThat(cash.path("expectedAt").asString().substring(0, 10)).isEqualTo(date);
                assertThat(OffsetDateTime.parse(cash.path("expectedAt").asString()).atZoneSameInstant(KST).toLocalDate().toString()).isEqualTo(date);
                assertThat(cash.path("direction").asString()).isEqualTo(id.startsWith(ids.get(2) + ":") ? "OUT" : "IN");
                // S15P21A308-492: 등록 시 설명이 버전에 동결돼 그대로 내려온다. 거래처는 주지 않았으니 null 이다.
                String description = id.equals(ids.getFirst()) ? "FE-005 single planned receipt"
                        : id.startsWith(ids.get(1) + ":") ? "FE-005 monthly planned receipt" : "FE-005 replaced monthly payment";
                assertThat(cash.path("description").asString()).isEqualTo(description);
                assertThat(cash.has("displayName")).isTrue();
                assertThat(cash.path("displayName").isNull()).isTrue();
                actual.put(id, cash.path("amount").asLong());
            }
            assertThat(actual).containsExactlyInAnyOrderEntriesOf(expected);
        }
    }

    /**
     * 다른 사용자의 **실제로 존재하는** 사업장에 접근하면 막힌다 (NFR-007 · QA-004).
     *
     * <h2>왜 기존 검사로 부족했는가</h2>
     * 지금까지 격리 검사는 둘뿐이었다 — 토큰 없이 요청하면 401, **존재하지 않는** 랜덤 매장이면 404.
     * 그 둘은 소유권을 증명하지 않는다. 없는 자원은 누구에게나 없고, 미인증 거절은 인증 검사다.
     * 소유권 판정은 "로그인한 다른 사용자가 남의 진짜 자원을 달라고 할 때" 만 드러난다.
     *
     * <h2>403 이 아니라 404 다</h2>
     * 403 을 주면 "그 사업장은 존재한다" 를 알려주는 셈이다 (공통 규약 §2).
     * Gateway 슬라이스 테스트(`BusinessGatewayControllerTest`)가 고정한 규약을 실제 기동 환경에서 확인한다.
     *
     * <h2>양쪽을 다 본다</h2>
     * 침입자가 주인 자원을 못 보는 것만 확인하면 **모든 요청이 404 인 고장**도 통과한다.
     * 그래서 침입자가 자기 사업장은 200 으로 볼 수 있다는 것을 함께 확인한다.
     */
    private void verifyCrossBusinessIsolation() throws Exception {
        String ownerToken = token;
        String otherEmail = "baseline-intruder@example.com";
        String otherPassword = "Intruder!2026";

        request("POST", "/api/v1/auth/signup",
                "{\"email\":\""+otherEmail+"\",\"password\":\""+otherPassword+"\",\"nickname\":\"격리검증\",\"termsAgreed\":true}",
                201, "Idempotency-Key", UUID.randomUUID().toString());
        long otherUser = jdbc.queryForObject("select user_id from core.app_user where email=?", Long.class, otherEmail);
        // Fixture identity, same shape as the owner. Auth still issues the JWT on login.
        jdbc.update("""
                insert into core.user_identity(user_id,identity_type,identity_hash,verified_at,created_at,public_id,verification_status)
                values(?,'CI','synthetic-intruder-ci-not-a-person',now(),now(),?,'VERIFIED')
                """, otherUser, "iv_" + com.github.f4b6a3.ulid.UlidCreator.getUlid());

        token = request("POST", "/api/v1/auth/login",
                "{\"email\":\""+otherEmail+"\",\"password\":\""+otherPassword+"\"}", 200).path("accessToken").asString();
        String otherBusiness = request("POST", "/api/v1/businesses", """
                {"name":"침입자 매장","industry":"CAFE","minimumReserveAmount":1000,"openedOn":"2021-01-01"}
                """, 201, "Idempotency-Key", UUID.randomUUID().toString()).path("businessId").asString();

        // 침입자는 자기 사업장을 볼 수 있다 — 아래 404 들이 "전부 막힘" 고장이 아님을 보인다.
        assertThat(request("GET", "/api/v1/businesses/" + otherBusiness, null, 200)
                .path("businessId").asString()).isEqualTo(otherBusiness);

        // 주인의 **진짜** 사업장·매장 자원을 침입자 토큰으로 요청한다. 전부 404 다.
        request("GET", "/api/v1/businesses/" + businessPublic, null, 404);
        request("GET", scope + "/twins/current", null, 404);
        request("GET", scope + "/transactions", null, 404);
        request("GET", scope + "/scenarios?status=SAVED", null, 404);
        // 쓰기도 막는다. 읽기만 막으면 남의 계획을 바꿀 수 있다.
        request("PATCH", "/api/v1/businesses/" + businessPublic, "{\"minimumReserveAmount\":1}", 404,
                "If-Match", "\"1\"");

        // 반대 방향도 같다 — 주인이라고 남의 사업장을 보지 못한다.
        token = ownerToken;
        request("GET", "/api/v1/businesses/" + otherBusiness, null, 404);
        // 주인은 자기 사업장을 그대로 본다.
        assertThat(request("GET", "/api/v1/businesses/" + businessPublic, null, 200)
                .path("businessId").asString()).isEqualTo(businessPublic);

        System.out.println("CROSS_BUSINESS_ISOLATION_VERIFIED owner=" + businessPublic + " other=" + otherBusiness);
    }

    private void verifyMonthDetail(YearMonth month) throws Exception {
        String path=scope+"/twins/2/months/"+month;
        var first=request("GET",path+"?size=8",null,200);
        assertThat(first.path("summary").path("cashIn").asLong()).isEqualTo(5000);
        assertThat(first.path("summary").path("cashOut").asLong()).isEqualTo(500);
        assertThat(first.path("summary").path("netCashFlow").asLong()).isEqualTo(4500);
        assertThat(first.path("summary").path("transactionCount").asLong()).isEqualTo(10);
        assertThat(first.path("items").size()).isEqualTo(8);
        assertThat(request("GET",path+"?size=8&page=2",null,200).path("items").size()).isEqualTo(2);
        assertThat(request("GET",path+"?direction=OUT",null,200).path("totalElements").asLong()).isEqualTo(5);
        jdbc.update("update financial.cash_flow_event set amount=99999,description='changed synthetic raw description' where business_id=?",business);
        assertThat(request("GET",path+"?size=8",null,200)).isEqualTo(first);
        jdbc.update("update financial.cash_flow_event set amount=case direction when 'IN' then 1000 else 100 end,description=null where business_id=?",business);
    }

    private void verifyOneCard(YearMonth frozenBaseMonth) throws Exception {
        // No public SCN create exists at this base. This is explicitly fixture setup, not public creation.
        long scenario=jdbc.queryForObject("""
                insert into simulation.scenario(business_id,store_id,created_by_user_id,name,status,created_at,updated_at,public_id)
                values(?,?,?,'Baseline one-card fixture','DRAFT',now(),now(),?) returning scenario_id
                """,Long.class,business,store,user,SCENARIO_PUBLIC);
        long version=jdbc.queryForObject("""
                insert into simulation.scenario_version(scenario_id,base_twin_version_id,version_no,created_at,created_by_user_id)
                values(?,2,1,now(),?) returning scenario_version_id
                """,Long.class,scenario,user);
        jdbc.update("update simulation.scenario set current_version_id=? where scenario_id=?",version,scenario);
        String path=scope+"/scenarios/"+SCENARIO_PUBLIC;
        var before=request("POST",path+"/preview","{\"inputVersion\":1,\"scenarioVersion\":1,\"twinVersion\":2}",200);
        String execution=frozenBaseMonth.plusMonths(1).toString();
        request("POST",path+"/cards","""
                {"kind":"DECISION","actionType":"ADVERTISING","title":"검증 지출",
                 "locked":false,"scheduleMode":"USER_SELECTED","runDurationMonths":1,"executionMonths":["%s"],"effects":[{
                 "effectRole":"DIRECT","effectType":"ONE_TIME_EXPENSE","enabled":true,"inputMode":"DIRECT","value":1500,"valueUnit":"KRW",
                 "direction":"INCREASE","valueOperation":"DELTA","scope":{"type":"STORE"},"changeCause":"COST_CHANGE","costLink":{"driver":"FIXED"},
                 "periodAnchor":"EACH_EXECUTION","startOffsetMonths":0,"durationMonths":1,"recurrence":"NONE",
                 "paymentTerms":{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0},"source":"USER_INPUT","confirmedByUser":true}]}
                """.formatted(execution),201,"If-Match","1","Idempotency-Key",UUID.randomUUID().toString());
        var after=request("POST",path+"/preview","{\"inputVersion\":2,\"scenarioVersion\":2,\"twinVersion\":2}",200);
        assertThat(after.path("resultKind").asString()).isEqualTo("PREVIEW");
        assertThat(after.path("monthly").size()).isEqualTo(12);
        assertThat(after.path("monthly").get(0).path("endingBalance")).isEqualTo(before.path("monthly").get(0).path("endingBalance"));
        for(int i=1;i<12;i++) assertThat(after.path("monthly").get(i).path("endingBalance").asLong())
                .isEqualTo(before.path("monthly").get(i).path("endingBalance").asLong()-1500);
        assertThat(jdbc.queryForObject("select count(*) from simulation.simulation_run",Long.class)).isZero();
    }

    private void verifyPublicScenario(YearMonth frozenBaseMonth) throws Exception {
        String createPath=scope+"/scenarios";
        String createBody="{\"name\":\"공개 실행 검증\",\"baseTwinVersion\":2,\"horizonMonths\":12}";
        String createKey=UUID.randomUUID().toString();
        var created=request("POST",createPath,createBody,201,"Idempotency-Key",createKey);
        assertThat(created.path("baseTwinVersion").asLong()).isEqualTo(2);
        assertThat(request("POST",createPath,createBody,200,"Idempotency-Key",createKey)).isEqualTo(created);
        request("POST",createPath,createBody,409,"Idempotency-Key",UUID.randomUUID().toString());
        assertThat(request("GET",createPath+"?status=DRAFT",null,200).path("content").size()).isEqualTo(1);
        String path=createPath+"/"+created.path("scenarioId").asString();
        var detail=request("GET",path,null,200);
        assertThat(detail.path("twinVersion").asLong()).isEqualTo(2);
        assertThat(lastHeaders.firstValue("ETag")).contains("\"1\"");
        var before=request("POST",path+"/preview","{\"inputVersion\":1,\"scenarioVersion\":1,\"twinVersion\":2}",200);
        String execution=frozenBaseMonth.plusMonths(1).toString();
        request("POST",path+"/cards","""
                {"kind":"DECISION","actionType":"ADVERTISING","title":"검증 지출",
                 "locked":false,"scheduleMode":"USER_SELECTED","runDurationMonths":1,"executionMonths":["%s"],"effects":[{
                 "effectRole":"DIRECT","effectType":"ONE_TIME_EXPENSE","enabled":true,"inputMode":"DIRECT","value":1500,"valueUnit":"KRW",
                 "direction":"INCREASE","valueOperation":"DELTA","scope":{"type":"STORE"},"changeCause":"COST_CHANGE","costLink":{"driver":"FIXED"},
                 "periodAnchor":"EACH_EXECUTION","startOffsetMonths":0,"durationMonths":1,"recurrence":"NONE",
                 "paymentTerms":{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0},"source":"USER_INPUT","confirmedByUser":true}]}
                """.formatted(execution),201,"If-Match","1","Idempotency-Key",UUID.randomUUID().toString());
        var after=request("POST",path+"/preview","{\"inputVersion\":2,\"scenarioVersion\":2,\"twinVersion\":2}",200);
        assertThat(after.path("resultKind").asString()).isEqualTo("PREVIEW");
        assertThat(after.path("monthly").size()).isEqualTo(12);
        assertThat(after.path("monthly").get(0).path("endingBalance")).isEqualTo(before.path("monthly").get(0).path("endingBalance"));
        for(int i=1;i<12;i++) assertThat(after.path("monthly").get(i).path("endingBalance").asLong())
                .isEqualTo(before.path("monthly").get(i).path("endingBalance").asLong()-1500);
        assertThat(jdbc.queryForObject("select count(*) from simulation.simulation_run",Long.class)).isZero();
        request("PATCH",path+"/timeline","""
          {"expectedScenarioVersion":2,"operatingPolicy":{"profileType":"MAX_REVENUE","reserveRatio":null,
           "basis":"BASELINE_REVENUE","targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"},"moves":[]}
          """,200);
        var latest=request("GET",path,null,200);
        assertThat(latest.path("scenarioVersion").asLong()).isEqualTo(3);
        assertThat(latest.path("operatingPolicy").path("profileType").asString()).isEqualTo("MAX_REVENUE");
        String executionKey=UUID.randomUUID().toString();
        String executionBody="{\"scenarioVersion\":3,\"twinVersion\":2,\"horizonMonths\":12}";
        var accepted=request("POST",path+"/simulations",executionBody,202,"Idempotency-Key",executionKey,"X-Request-Id","req-core354");
        String jobId=accepted.path("jobId").asString();
        assertThat(jobId).isNotBlank();
        assertThat(request("POST",path+"/simulations",executionBody,200,"Idempotency-Key",executionKey).path("jobId").asString()).isEqualTo(jobId);
        String jobPath="/api/v1/businesses/"+businessPublic+"/jobs/"+jobId;
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofMillis(700)).untilAsserted(()->{
            var job=request("GET",jobPath,null,200);
            assertThat(job.path("status").asString()).as(job.toString()).isEqualTo("SUCCEEDED");
        });
        var done=request("GET",jobPath,null,200);
        assertThat(done.path("resultRef").path("id").asString()).isNotBlank();
        assertThat(jdbc.queryForObject("select count(*) from simulation.simulation_run",Long.class)).isEqualTo(1);
        request("POST",path+"/simulations",executionBody.replace("\"scenarioVersion\":3","\"scenarioVersion\":4"),409,"Idempotency-Key",executionKey);
        verifySavedRoundTrip(created.path("scenarioId").asString(), done.path("resultRef").path("id").asString(), after.path("monthly").get(11).path("endingBalance").asLong());
        assertThat(Files.readAllLines(output.resolve("simulation-service.log"))).anySatisfy(line ->
                assertThat(line).contains("req-core354", "jobId="+jobId, "실행 시작"));
        verifyLiveCardEditing(frozenBaseMonth);
        if (Boolean.getBoolean("baseline.e2e.alertTypes")) verifyAlertTypePreferences(created.path("scenarioId").asString(), done.path("resultRef").path("id").asString());

        if (ANOMALY_E2E) verifyAnomalyAlerts();
        System.out.println("CORE_TRACE_VERIFIED requestId=req-core354 job="+jobId);
        System.out.println("CORE_PUBLIC_VERIFIED draft="+created.path("scenarioId").asString()+" scenarioVersion=3 twinVersion=2 job="+jobId+" result="+done.path("resultRef").path("id").asString());
    }

    /** Dated Seed -> real collection -> explicit user review -> detector -> public alert evidence. */
    private void verifyCafeAnomalyPublicChain() throws Exception {
        String bp = "/api/v1/businesses/" + businessPublic;
        LocalDate day = heldCardAsOf.minusDays(1);
        String txPath = scope + "/transactions?from=" + day.minusDays(28) + "&to=" + day
                + "&size=100&keyword=" + URLEncoder.encode("시연 소모품", StandardCharsets.UTF_8);
        var transactions = request("GET", txPath, null, 200).path("content");
        assertThat(transactions.size()).isEqualTo(11);
        String largeId = null;
        for (var tx : transactions) {
            String id = tx.path("eventId").asString();
            assertThat(id).startsWith("cfe_");
            if (tx.path("amount").asLong() == 330000) largeId = id;
            request("PATCH", scope + "/transactions/" + id,
                    "{\"applyScope\":\"THIS_ONLY\",\"category\":\"VARIABLE_OPEX\",\"excluded\":false}", 200);
        }
        assertThat(largeId).isNotNull();
        long before = buildSeedTwin("CLASSIFICATION_CHANGED");
        var large = awaitCafeAlert("LARGE_EXPENSE");
        assertThat(large.path("causeEventIds").toString()).contains(largeId);
        assertThat(large.path("currentValue").path("amount").asLong()).isEqualTo(330000);
        assertThat(large.path("previousValue").path("amount").asLong()).isEqualTo(30000);
        assertThat(large.path("twinVersion").asLong()).isEqualTo(before);
        assertThat(large.path("detector").path("sampleCount").asInt()).isGreaterThanOrEqualTo(10);
        if (day.getDayOfWeek() == DayOfWeek.MONDAY) {
            assertThat(request("GET", bp + "/alerts?type=SALES_DROP", null, 200).path("content").isEmpty()).isTrue();
        } else {
            var sales = awaitCafeAlert("SALES_DROP");
            assertThat(sales.path("currentValue").path("amount").asLong())
                    .isLessThan(sales.path("previousValue").path("amount").asLong());
        }
        buildSeedTwin("CLASSIFICATION_CHANGED");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM financial.outbox_event o WHERE o.business_id=? AND o.event_type='ANOMALY_DETECTED'
                AND NOT EXISTS(SELECT 1 FROM notification.processed_event p WHERE p.event_id=o.event_id AND p.processing_mode='LIVE')
                """, Long.class, business)).isZero());
        assertThat(request("GET", bp + "/alerts?type=LARGE_EXPENSE", null, 200).path("content").size()).isEqualTo(1);
        System.out.println("CAFE_ANOMALY_PUBLIC_VERIFIED asOf=" + heldCardAsOf + " largeExpense=30000:330000 closedDay=" + (day.getDayOfWeek()==DayOfWeek.MONDAY));
    }

    private JsonNode awaitCafeAlert(String type) throws Exception {
        String bp = "/api/v1/businesses/" + businessPublic;
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofMillis(700)).untilAsserted(() ->
                assertThat(request("GET", bp + "/alerts?type=" + type, null, 200).path("content").size()).isEqualTo(1));
        var row = request("GET", bp + "/alerts?type=" + type, null, 200).path("content").get(0);
        return request("GET", bp + "/alerts/" + row.path("alertId").asString(), null, 200);
    }

    /** 290/BE-045: real source -> public Twin Job -> Outbox/Kafka -> public receipt. */
    private void verifyAnomalyAlerts() throws Exception {
        String businessPath = "/api/v1/businesses/" + businessPublic;
        request("PUT", businessPath + "/notification-preferences",
                "{\"autoReevaluationEnabled\":false,\"inAppAlertEnabled\":true,\"pushEnabled\":false}", 200);
        LocalDate day = LocalDate.now(KST).minusDays(1);
        String cause = null;
        for (int i = 0; i <= 10; i++) {
            String id = "cfe_" + com.github.f4b6a3.ulid.UlidCreator.getUlid();
            if (i == 0) cause = id;
            jdbc.update("""
              INSERT INTO financial.cash_flow_event(business_id,store_id,event_type,direction,amount,flow_status,occurred_at,
                category,source_type,affects_cash_balance,is_excluded,is_one_time,classification_source,user_confirmed,
                review_status,public_id,created_at,updated_at)
              VALUES(?,?,'BANK_TRANSACTION','OUT',?,'OBSERVED',?,'OTHER','BANK',true,false,false,'USER',true,'CONFIRMED',?,now(),now())
              """, business, store, i == 0 ? 100000 : 30000, day.minusDays(i).atStartOfDay(KST).toOffsetDateTime(), id);
        }
        long version = buildSeedTwin("CLASSIFICATION_CHANGED");
        String sourceId = cause;
        String listPath = businessPath + "/alerts?type=LARGE_EXPENSE";
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofMillis(700)).untilAsserted(() ->
                assertThat(request("GET", listPath, null, 200).path("content").size()).isEqualTo(1));
        var list = request("GET", listPath, null, 200);
        String alertId = list.path("content").get(0).path("alertId").asString();
        var detail = request("GET", businessPath + "/alerts/" + alertId, null, 200);
        assertThat(detail.path("causeEventIds").toString()).contains(sourceId);
        assertThat(detail.path("currentValue").path("amount").asLong()).isEqualTo(100000);
        assertThat(detail.path("previousValue").path("amount").asLong()).isEqualTo(30000);
        assertThat(detail.path("twinVersion").asLong()).isEqualTo(version);
        assertThat(detail.path("detector").path("sampleCount").asInt()).isGreaterThanOrEqualTo(10);
        buildSeedTwin("CLASSIFICATION_CHANGED");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                """
                SELECT count(*) FROM financial.outbox_event o
                WHERE o.business_id=? AND o.event_type='ANOMALY_DETECTED'
                  AND NOT EXISTS(SELECT 1 FROM notification.processed_event p WHERE p.event_id=o.event_id AND p.processing_mode='LIVE')
                """,
                Long.class, business)).isZero());
        assertThat(request("GET", listPath, null, 200).path("content").size()).isEqualTo(1);
        System.out.println("ANOMALY_PUBLIC_VERIFIED type=LARGE_EXPENSE twin="+version+" evidence=30000:100000 autoConsent=false receipt=1");
    }

    /** 300/FE-010 and 301/FE-011 public persistence, optimistic locking and preview contract. */
    private void verifyLiveCardEditing(YearMonth base) throws Exception {
        var created = request("POST", scope+"/scenarios", "{\"name\":\"편집 인수\",\"baseTwinVersion\":2,\"horizonMonths\":12}",
                201, "Idempotency-Key", UUID.randomUUID().toString());
        String path = scope+"/scenarios/"+created.path("scenarioId").asString();
        request("POST", path+"/cards", """
                {"kind":"DECISION","actionType":"ADVERTISING","title":"편집 광고","locked":false,
                 "scheduleMode":"USER_SELECTED","runDurationMonths":1,"executionMonths":["%s","%s"],"effects":[{
                 "effectRole":"DIRECT","effectType":"RECURRING_EXPENSE","enabled":true,"inputMode":"DIRECT","value":1500,"valueUnit":"KRW",
                 "direction":"INCREASE","valueOperation":"DELTA","scope":{"type":"STORE"},"changeCause":"COST_CHANGE","costLink":{"driver":"FIXED"},
                 "periodAnchor":"EACH_EXECUTION","startOffsetMonths":0,"durationMonths":1,"recurrence":"MONTHLY","paymentTerms":{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0},"source":"USER_INPUT","confirmedByUser":true}]}
                """.formatted(base.plusMonths(1),base.plusMonths(4)),201,"If-Match","1","Idempotency-Key",UUID.randomUUID().toString());
        var original = request("GET",path,null,200).path("cards").get(0);
        String cardPath = path+"/cards/"+original.path("cardId").asString();
        String direct = original.path("effects").get(0).toString();
        String effect = """
                {"effectRole":"BUTTERFLY","effectType":"REVENUE_RATE_CHANGE","enabled":true,"inputMode":"DIRECT","value":0.1,"valueUnit":"RATE",
                 "direction":"INCREASE","valueOperation":"DELTA","scope":{"type":"STORE"},"changeCause":"USER_ESTIMATE",
                 "rateBasis":"BASELINE_REVENUE","periodAnchor":"FIRST_EXECUTION","startOffsetMonths":0,"durationMonths":2,
                 "recurrence":"NONE","source":"USER_INPUT","confirmedByUser":true}
                """;
        request("PATCH",cardPath,"{\"effects\":["+direct+","+effect+"]}",200,"If-Match","2");
        var saved = request("GET",path,null,200).path("cards").get(0);
        assertThat(saved.path("effects").get(0)).isEqualTo(original.path("effects").get(0));
        assertThat(saved.path("effects").get(1).path("value").asDouble()).isEqualTo(0.1);
        assertThat(saved.path("effects").get(1).path("durationMonths").asInt()).isEqualTo(2);
        request("POST",path+"/preview","{\"inputVersion\":3,\"scenarioVersion\":3,\"twinVersion\":2}",200);
        String savedEffect = saved.path("effects").get(1).toString();
        request("PATCH",cardPath,"{\"effects\":["+direct+","+savedEffect.replace("\"enabled\":true","\"enabled\":false")+"]}",200,"If-Match","3");
        request("PATCH",cardPath,"{\"locked\":true}",409,"If-Match","3");
        var disabled = request("GET",path,null,200).path("cards").get(0).path("effects").get(1);
        assertThat(disabled.path("enabled").asBoolean()).isFalse();
        assertThat(disabled.path("effectId")).isEqualTo(saved.path("effects").get(1).path("effectId"));
        request("PATCH",cardPath,json.writeValueAsString(Map.of("locked",true,"scheduleMode","USER_SELECTED",
                "executionMonths",List.of(base.plusMonths(2).toString(),base.plusMonths(5).toString()),"allowedMonths",List.of(),"runDurationMonths",1)),200,"If-Match","4");
        var moved = request("GET",path,null,200).path("cards").get(0);
        assertThat(moved.path("locked").asBoolean()).isTrue();
        assertThat(moved.path("executionMonths").get(1).asString()).isEqualTo(base.plusMonths(5).toString());
        request("PATCH",cardPath,json.writeValueAsString(Map.of("locked",false,"scheduleMode","USER_SELECTED",
                "executionMonths",List.of(base.plusMonths(3).toString(),base.plusMonths(6).toString()),"allowedMonths",List.of(),"runDurationMonths",1)),200,"If-Match","5");
        var preview=request("POST",path+"/preview","{\"inputVersion\":6,\"scenarioVersion\":6,\"twinVersion\":2}",200);
        assertThat(preview.path("previewStatus").asString()).isEqualTo("READY");
        assertThat(preview.path("scenarioVersion").asLong()).isEqualTo(6);
        assertThat(preview.path("monthly").size()).isEqualTo(12);
        System.out.println("LIVE_CARD_EDIT_VERIFIED placement=all-occurrences unlock=atomic effectId=preserved toggle=persisted staleWrite=409 previewVersion=6");
        verifyCustomCard(path, base);
        if (RECOMMENDATION_E2E) {
            // This owned editing draft has completed its assertions; free the single-draft slot publicly.
            request("DELETE",path,null,204,"If-Match","\"9\"");
            verifyRecommendationPlacement(base);
        }
    }

    /** FE-022-1: public settings control real Notification consumption of owned synthetic risk events. */
    private void verifyAlertTypePreferences(String scenarioId, String resultId) throws Exception {
        String path="/api/v1/businesses/"+businessPublic+"/notification-preferences";
        var initial=request("GET",path,null,200);
        assertThat(initial.path("typeSettings").size()).isEqualTo(9);
        request("PUT",path,"{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":{\"SCENARIO_RISK_CHANGED\":false}}",200);
        request("PUT",path,"{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true}",200);
        assertThat(request("GET",path,null,200).path("typeSettings").path("SCENARIO_RISK_CHANGED").asBoolean()).isFalse();
        emitPreferenceRisk(scenarioId,resultId,101);
        String alerts="/api/v1/businesses/"+businessPublic+"/alerts?type=SCENARIO_RISK_CHANGED";
        assertThat(request("GET",alerts,null,200).path("unreadCount").asLong()).isZero();
        request("PUT",path,"{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":{\"SCENARIO_RISK_CHANGED\":true}}",200);
        emitPreferenceRisk(scenarioId,resultId,102);
        assertThat(request("GET",alerts,null,200).path("unreadCount").asLong()).isEqualTo(1);
        request("PUT",path,"{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":{\"SCENARIO_RISK_CHANGED\":false}}",200);
        assertThat(request("GET",alerts,null,200).path("unreadCount").asLong()).isEqualTo(1);
        request("PUT",path,"{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"typeSettings\":{\"UNKNOWN\":true}}",400);
        System.out.println("ALERT_TYPES_PUBLIC_VERIFIED partialPatch=preserved disabled=noReceipt enabled=newReceipt history=preserved invalid=400");
    }
    private void emitPreferenceRisk(String scenarioId,String resultId,long version) throws Exception {
        String id=UUID.randomUUID().toString();
        var event=json.createObjectNode();
        event.put("eventId",id).put("eventType","SCENARIO_RISK_CHANGED").put("schemaVersion",1).put("occurredAt",Instant.now().toString()).put("businessId",business);
        var payload=event.putObject("payload");
        payload.put("storeId",store).put("scenarioId",scenarioId).put("scenarioVersion",3).put("twinVersion",version).put("previousResultId",resultId).put("currentResultId",resultId).put("dedupKey","SCENARIO_RISK:"+scenarioId+":twin"+version);
        payload.putObject("verdict").put("before","SAFE").put("after","CASH_GAP");
        payload.putObject("minimumMonthEndBalance").put("before",10000).put("after",-2000).put("delta",-12000);
        payload.putObject("cashGap").putNull("before").put("after","2027-01").put("change","APPEARED");
        Properties config=new Properties();
        config.put("bootstrap.servers",kafkaBootstrapServers);
        config.put("key.serializer","org.apache.kafka.common.serialization.StringSerializer");
        config.put("value.serializer","org.apache.kafka.common.serialization.StringSerializer");
        try(var producer=new org.apache.kafka.clients.producer.KafkaProducer<String,String>(config)) {
            producer.send(new org.apache.kafka.clients.producer.ProducerRecord<>("SCENARIO_RISK_CHANGED",Long.toString(business),json.writeValueAsString(event))).get(15,TimeUnit.SECONDS);
        }
        await().atMost(Duration.ofSeconds(30)).untilAsserted(()->assertThat(jdbc.queryForObject("SELECT count(*) FROM notification.alert_source_event WHERE business_id=? AND dedup_key=?",Long.class,business,"SCENARIO_RISK:"+scenarioId+":twin"+version)).isEqualTo(1));
    }

    /** FE-010: actual authenticated CARD-06 -> JOB-01/OPT-02 -> CARD-07, with frozen repeated rounds. */
    private void verifyRecommendationPlacement(YearMonth base) throws Exception {
        var created = request("POST", scope+"/scenarios", "{\"name\":\"추천 배치 인수\",\"baseTwinVersion\":2,\"horizonMonths\":12}",
                201, "Idempotency-Key", UUID.randomUUID().toString());
        String path = scope+"/scenarios/"+created.path("scenarioId").asString();
        var added = request("POST", path+"/cards", """
                {"kind":"DECISION","actionType":"ADVERTISING","title":"반복 추천 광고","locked":false,
                 "scheduleMode":"AUTO_PLACED","runDurationMonths":1,"executionMonths":["%s","%s"],
                 "allowedMonths":["%s","%s","%s","%s"],"effects":[{
                 "effectRole":"DIRECT","effectType":"RECURRING_EXPENSE","enabled":true,"inputMode":"DIRECT","value":100,"valueUnit":"KRW",
                 "direction":"INCREASE","valueOperation":"DELTA","scope":{"type":"STORE"},"changeCause":"COST_CHANGE","costLink":{"driver":"FIXED"},
                 "periodAnchor":"EACH_EXECUTION","startOffsetMonths":0,"durationMonths":1,"recurrence":"MONTHLY",
                 "paymentTerms":{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0},"source":"USER_INPUT","confirmedByUser":true}]}
                """.formatted(base.plusMonths(1),base.plusMonths(4),base.plusMonths(1),base.plusMonths(2),base.plusMonths(4),base.plusMonths(5)),
                201,"If-Match","1","Idempotency-Key",UUID.randomUUID().toString());
        String cardId = added.path("cardId").asString();
        request("PATCH",path+"/timeline","""
                {"expectedScenarioVersion":2,"operatingPolicy":{"profileType":"MAX_REVENUE","reserveRatio":null,
                 "basis":"BASELINE_REVENUE","targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"},"moves":[]}
                """,200);
        var before = request("GET",path,null,200);
        var policy = json.readTree("""
                {"profileType":"KEEP_RESERVE","reserveRatio":0.3,"basis":"BASELINE_REVENUE",
                 "targetMetric":"MONTH_END_CASH_BALANCE","policyVersion":"V6_20260908"}
                """);
        var synchronous = request("POST",path+"/operating-profile", recommendationRequest(3, policy),200);
        assertThat(synchronous.path("operatingPolicy")).isEqualTo(policy);
        assertThat(synchronous.path("placements").get(0).path("executionMonths").size()).isEqualTo(2);
        String syncId = synchronous.path("optimizationId").asString();
        assertThat(syncId).startsWith("opt_");
        var syncResult = request("GET",scope+"/optimizations/"+syncId,null,200);
        assertThat(syncResult.path("feasible").asBoolean()).isTrue();
        assertThat(request("GET",path,null,200)).isEqualTo(before);
        var syncApproval = recommendationApproval(syncResult, policy, cardId, 3);
        assertThat(syncApproval.path("source")).isEqualTo(synchronous.path("source"));
        approveRecommendation(path, syncApproval, 3, cardId);

        // Expand only the permitted months. 12 > the owned test process's N_TARGET=4 forces the Job path.
        List<String> horizon = java.util.stream.IntStream.range(0,12).mapToObj(i -> base.plusMonths(i).toString()).toList();
        var approved = request("GET",path,null,200);
        request("PATCH",path+"/cards/"+cardId,json.writeValueAsString(Map.of("scheduleMode","AUTO_PLACED",
                "allowedMonths",horizon,"executionMonths",approved.path("cards").get(0).path("executionMonths"),"runDurationMonths",1)),
                200,"If-Match","4");
        var asyncBefore = request("GET",path,null,200);
        var asyncPolicy = (tools.jackson.databind.node.ObjectNode) policy.deepCopy();
        asyncPolicy.put("reserveRatio",0.4);
        String key = UUID.randomUUID().toString();
        String requestBody = recommendationRequest(5, asyncPolicy);
        var accepted = request("POST",path+"/operating-profile",requestBody,202,"Idempotency-Key",key);
        String jobId = accepted.path("jobId").asString();
        assertThat(lastHeaders.firstValue("Location").orElseThrow()).endsWith("/jobs/"+jobId);
        assertThat(request("POST",path+"/operating-profile",requestBody,200,"Idempotency-Key",key).path("jobId").asString()).isEqualTo(jobId);
        String asyncId = awaitResult(jobId);
        assertThat(request("GET","/api/v1/businesses/"+businessPublic+"/jobs/"+jobId,null,200)
                .path("resultRef").path("type").asString()).isEqualTo("OPTIMIZATION_RUN");
        var asyncResult = request("GET",scope+"/optimizations/"+asyncId,null,200);
        assertThat(asyncResult.path("feasible").asBoolean()).isTrue();
        assertThat(asyncResult.path("evaluatedCandidates").asInt()).isPositive();
        assertThat(request("GET",path,null,200)).isEqualTo(asyncBefore);
        assertThat(request("GET",scope+"/optimizations/"+syncId,null,200)).isEqualTo(syncResult);
        var asyncApproval = recommendationApproval(asyncResult, asyncPolicy, cardId, 5);
        request("GET",scope.replace(STORE_PUBLIC,"str_wrong")+"/optimizations/"+asyncId,null,404);
        approveRecommendation(path, asyncApproval, 5, cardId);
        var preview = request("POST",path+"/preview","{\"inputVersion\":6,\"scenarioVersion\":6,\"twinVersion\":2}",200);
        assertThat(preview.path("previewStatus").asString()).isEqualTo("READY");
        assertThat(preview.path("monthly").size()).isEqualTo(12);
        String jobsPath="/api/v1/businesses/"+businessPublic+"/jobs/";
        request("POST",jobsPath+jobId+"/cancel","{}",409);
        // Pause only this owned service's dispatch so cancellation cannot race a tiny candidate search.
        restartOwned("simulation-service",true);
        var cancellationDraft=request("GET",path,null,200);
        var queued=request("POST",path+"/operating-profile",recommendationRequest(6,asyncPolicy),202,
                "Idempotency-Key",UUID.randomUUID().toString());
        String cancelledId=queued.path("jobId").asString();
        assertThat(request("GET",jobsPath+cancelledId,null,200).path("status").asString()).isEqualTo("QUEUED");
        assertThat(request("POST",jobsPath+cancelledId+"/cancel","{}",200).path("status").asString()).isEqualTo("CANCELLED");
        request("POST",jobsPath+cancelledId+"/cancel","{}",200);
        var cancelled=request("GET",jobsPath+cancelledId,null,200);
        assertThat(cancelled.path("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.path("resultRef").isNull()).isTrue();
        assertThat(request("GET",path,null,200)).isEqualTo(cancellationDraft);
        restartOwned("simulation-service",false);
        System.out.println("RECOMMENDATION_PUBLIC_VERIFIED sync="+syncId+" async="+asyncId+" job="+jobId
                +" rounds=2 requestedPolicy=preserved approval=explicit wrongStore=404 previewVersion=6 queuedCancel=200 finishedCancel=409");
    }

    private String recommendationRequest(long version, JsonNode policy) throws Exception {
        return json.writeValueAsString(Map.of("operatingPolicy",policy,"autoPlace",true,
                "expectedScenarioVersion",version,"expectedTwinVersion",2));
    }

    private JsonNode recommendationApproval(JsonNode result, JsonNode policy, String cardId, long version) {
        JsonNode selected = null;
        for (JsonNode plan : result.path("plans")) {
            if ("KEEP_RESERVE".equals(plan.path("perspective").asString())) selected = plan;
        }
        assertThat(selected).as("KEEP_RESERVE selected plan").isNotNull();
        var approval = selected.path("approval");
        assertThat(approval.path("operatingPolicy")).isEqualTo(policy);
        assertThat(approval.path("source").path("scenarioVersion").asLong()).isEqualTo(version);
        assertThat(approval.path("source").path("twinVersion").asLong()).isEqualTo(2);
        var move = approval.path("moves").get(0);
        assertThat(move.path("cardId").asString()).isEqualTo(cardId);
        assertThat(move.path("executionMonths").size()).isEqualTo(2);
        assertThat(move.path("runDurationMonths").asInt()).isEqualTo(1);
        assertThat(java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.parse(move.path("executionMonths").get(0).asString()),
                YearMonth.parse(move.path("executionMonths").get(1).asString()))).isEqualTo(3);
        return approval;
    }

    private void approveRecommendation(String path, JsonNode approval, long version, String cardId) throws Exception {
        var body = (tools.jackson.databind.node.ObjectNode) approval.deepCopy();
        body.put("expectedScenarioVersion",version);
        request("PATCH",path+"/timeline",json.writeValueAsString(body),200);
        var detail = request("GET",path,null,200);
        assertThat(detail.path("scenarioVersion").asLong()).isEqualTo(version+1);
        assertThat(detail.path("operatingPolicy")).isEqualTo(approval.path("operatingPolicy"));
        var saved = detail.path("cards").get(0);
        var move = approval.path("moves").get(0);
        assertThat(saved.path("cardId").asString()).isEqualTo(cardId);
        for (String field : List.of("executionMonths","allowedMonths","runDurationMonths","scheduleMode"))
            assertThat(saved.path(field)).as(field).isEqualTo(move.path(field));
        request("PATCH",path+"/timeline",json.writeValueAsString(body),409);
    }
    /** 302 / FE-012: same payload as direct card form, then existing schedule/effects. */
    private void verifyCustomCard(String path, YearMonth base) throws Exception {
        String body = """
                {"kind":"DECISION","actionType":"CUSTOM","title":"직접 만든 광고","locked":false,
                 "scheduleMode":"USER_SELECTED","runDurationMonths":null,"executionMonths":[],"allowedMonths":[],"effects":[{
                 "effectRole":"DIRECT","effectType":"ONE_TIME_EXPENSE","enabled":true,"inputMode":"DIRECT","value":15000,"valueUnit":"KRW",
                 "direction":"INCREASE","valueOperation":"DELTA","rateBasis":null,"scope":{"type":"STORE","referenceKey":null},
                 "changeCause":"USER_ESTIMATE","costLink":null,"periodAnchor":"EACH_EXECUTION","startOffsetMonths":0,"durationMonths":null,
                 "recurrence":"NONE","paymentTerms":{"mode":"LUMP_SUM","installmentMonths":1,"upfrontRate":0},"source":"USER_INPUT","confirmedByUser":true}]}
                """;
        String key=UUID.randomUUID().toString();
        var added=request("POST",path+"/cards",body,201,"If-Match","6","Idempotency-Key",key);
        String id=added.path("cardId").asString();
        assertThat(id).isNotBlank();
        assertThat(request("POST",path+"/cards",body,200,"If-Match","6","Idempotency-Key",key).path("cardId").asString()).isEqualTo(id);
        var detail=request("GET",path,null,200);
        assertThat(detail.path("cards").size()).isEqualTo(2);
        var custom=detail.path("cards").get(1);
        assertThat(custom.path("cardId").asString()).isEqualTo(id);
        assertThat(custom.path("actionType").asString()).isEqualTo("CUSTOM");
        assertThat(custom.path("status").asString()).isEqualTo("INCOMPLETE");
        assertThat(custom.path("effects").get(0).path("value").asLong()).isEqualTo(15000);
        var effect=(tools.jackson.databind.node.ObjectNode)custom.path("effects").get(0).deepCopy();
        effect.put("durationMonths",1);
        request("PATCH",path+"/cards/"+id,"{\"effects\":["+effect+"]}",200,"If-Match","7");
        request("PATCH",path+"/cards/"+id,json.writeValueAsString(Map.of("scheduleMode","USER_SELECTED",
                "executionMonths",List.of(base.plusMonths(1).toString()),"allowedMonths",List.of(),"runDurationMonths",1)),200,"If-Match","8");
        var preview=request("POST",path+"/preview","{\"inputVersion\":9,\"scenarioVersion\":9,\"twinVersion\":2}",200);
        assertThat(preview.path("previewStatus").asString()).isEqualTo("READY");
        System.out.println("CUSTOM_CARD_VERIFIED create=201 retry=200 restored=15000 schedule=confirmed previewVersion=9");
    }
    private void verifySavedRoundTrip(String scenarioId, String result, long expectedEndingBalance) throws Exception {
        String resultPath=scope+"/simulation-results/"+result;
        var report=request("GET",resultPath,null,200);
        assertThat(report.path("scenarioId").asString()).isEqualTo(scenarioId);
        assertThat(report.path("summary").path("endingBalance").asLong()).isEqualTo(expectedEndingBalance);
        assertThat(report.path("scenarioMonthly").get(11).path("endingBalance").asLong()).isEqualTo(expectedEndingBalance);
        assertThat(report.path("basis").path("scenarioVersion").asLong()).isEqualTo(3);
        assertThat(request("GET",resultPath+"/daily",null,200).path("days").size()).isEqualTo(30);
        String path=scope+"/scenarios/"+scenarioId;
        String body=json.writeValueAsString(Map.of("name","통합 검증 저장 계획","resultId",result));
        request("POST",path+"/save",body,409,"If-Match","\"1\"");
        var saved=request("POST",path+"/save",body,200,"If-Match","\"3\"");
        assertThat(saved.path("scenarioVersion").asLong()).isEqualTo(3);
        assertThat(saved.path("snapshotId").asString()).startsWith("snp_");
        assertThat(lastHeaders.firstValue("ETag").orElseThrow()).isEqualTo("\"3\"");
        var history=request("GET",scope+"/scenarios?status=SAVED",null,200);
        assertThat(history.path("content").get(0).path("snapshotId")).isEqualTo(saved.path("snapshotId"));
        String latest;
        if (RECOVERY_E2E) latest=verifyFailureRecovery(path, resultPath, report, expectedEndingBalance);
        else {
            String key=UUID.randomUUID().toString();
            String reevaluate="{\"trigger\":\"USER_REQUESTED\",\"expectedScenarioVersion\":3,\"expectedTwinVersion\":2,\"compareWithSaved\":true}";
            var accepted=request("POST",path+"/reevaluate",reevaluate,202,"Idempotency-Key",key);
            latest=awaitResult(accepted.path("jobId").asString());
            var replay=request("POST",path+"/reevaluate",reevaluate,200,"Idempotency-Key",key);
            assertThat(replay.path("jobId")).isEqualTo(accepted.path("jobId"));
        }
        assertThat(request("GET",scope+"/simulation-results/"+latest,null,200).path("resultKind").asString()).isEqualTo("REEVALUATED");
        assertThat(request("GET",resultPath,null,200)).isEqualTo(report);
        var after=request("GET",scope+"/scenarios?status=SAVED",null,200).path("content").get(0);
        assertThat(after.path("savedEvaluation").path("resultId").asString()).isEqualTo(result);
        assertThat(after.path("latestReevaluation").path("resultId").asString()).isEqualTo(latest);
        assertThat(after.path("snapshotId")).isEqualTo(saved.path("snapshotId"));
        assertThat(request("GET",scope+"/simulation-results/"+latest,null,200).path("summary").path("endingBalance").asLong()).isEqualTo(expectedEndingBalance);
        request("POST",path+"/activate",null,200);
        assertThat(request("GET",scope+"/scenarios?status=ACTIVE",null,200).path("content").get(0).path("scenarioId").asString()).isEqualTo(scenarioId);
        var activePage=request("GET",scope+"/scenarios?status=ACTIVE&includeEvaluationSummary=true&includeCardTimeline=true&page=0&size=20",null,200);
        assertThat(activePage.path("page").path("totalElements").asInt()).isEqualTo(1);
        var active=activePage.path("content").get(0);
        var activeReport=request("GET",scope+"/simulation-results/"+active.path("latestReevaluation").path("resultId").asString(),null,200);
        assertThat(activeReport.path("scenarioId")).isEqualTo(active.path("scenarioId"));
        assertThat(activeReport.path("basis").path("scenarioVersion")).isEqualTo(active.path("scenarioVersion"));
        assertThat(activeReport.path("basis").path("twinVersion")).isEqualTo(active.path("latestReevaluation").path("twinVersion"));
        assertThat(activeReport.path("monthlyRisk").path("minimumMonthEndBalance")).isEqualTo(active.path("latestReevaluation").path("minimumMonthEndBalance"));
        var reportGap=activeReport.path("monthlyRisk").path("firstCashGapMonth");
        var summaryGap=active.path("latestReevaluation").path("firstCashGapMonth");
        assertThat(reportGap.isMissingNode() || reportGap.isNull() ? null : reportGap.asString())
                .isEqualTo(summaryGap.isNull() ? null : summaryGap.asString());
        assertThat(active.path("cardTimeline").size()).isPositive();
        assertThat(activeReport.path("scenarioMonthly").size()).isEqualTo(12);
        System.out.println("ACTIVE_DASHBOARD_PUBLIC_VERIFIED scenario="+scenarioId+" result="+latest+" months=12 cards="+active.path("cardTimeline").size());
        System.out.println("CORE_SAVED_VERIFIED scenario="+scenarioId+" final="+result+" reevaluated="+latest+" snapshot="+saved.path("snapshotId").asString()+" endingBalance="+expectedEndingBalance);
        if (AUTOMATIC_E2E) verifyAutomaticReevaluation(scenarioId, resultPath, report);
    }

    private void verifyAutomaticReevaluation(String scenarioId, String savedResultPath, JsonNode savedReport) throws Exception {
        // Enable only after the fixture business is known; never assume its sequence ID.
        var simulation = launchers.get("simulation-service");
        int gate = simulation.command().indexOf("--apseogage.reevaluation.automatic.enabled=false");
        simulation.command().set(gate, "--apseogage.reevaluation.automatic.enabled=true");
        simulation.environment().put("AUTOMATIC_REEVALUATION_ALLOWED_BUSINESS_IDS", Long.toString(business));
        simulation.environment().put("AUTOMATIC_REEVALUATION_CONSUMER_GROUP_ID", "simulation-twin-canary-e2e-v1");
        String businessPath = "/api/v1/businesses/" + businessPublic;
        request("PUT", businessPath + "/notification-preferences",
                "{\"autoReevaluationEnabled\":true,\"inAppAlertEnabled\":true,\"pushEnabled\":false}", 200);
        var approval = (tools.jackson.databind.node.ObjectNode) json.readTree(approvedAssumptionsBody);
        // Explicit test approval changes frozen rent enough to create a meaningful risk change.
        ((tools.jackson.databind.node.ObjectNode) approval.path("baselineAssumptions").path("costs").get(0)).put("amount", 200000);
        // Wrong but well-formed service credential must fail closed, then recover through JOB-03.
        launchers.get("simulation-service").environment().put("AUTOMATIC_REEVALUATION_SERVICE_TOKEN", UUID.randomUUID().toString());
        restartOwned("simulation-service", false);
        var next = request("PUT", scope + "/twins/current/assumptions", json.writeValueAsString(approval),
                200, "If-Match", "2", "Idempotency-Key", UUID.randomUUID().toString());
        long twin = next.path("twinVersion").asLong();
        assertThat(twin).isEqualTo(3);
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofMillis(500)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT count(*) FROM simulation.simulation_job WHERE business_id=? AND store_id=? "
                        + "AND scenario_public_id=? AND trigger_type='TWIN_UPDATED' AND twin_version_no=?", Long.class,
                        business, store, scenarioId, twin)).isEqualTo(1));
        String autoJob = jdbc.queryForObject("SELECT public_id FROM simulation.simulation_job WHERE business_id=? "
                + "AND scenario_public_id=? AND trigger_type='TWIN_UPDATED' AND twin_version_no=?", String.class, business, scenarioId, twin);
        String jobs = businessPath + "/jobs/";
        await().atMost(Duration.ofSeconds(90)).pollInterval(Duration.ofMillis(500)).untilAsserted(() ->
                assertThat(request("GET", jobs + autoJob, null, 200).path("status").asString()).isEqualTo("FAILED"));
        var failed = request("GET", jobs + autoJob, null, 200);
        assertThat(failed.path("error").path("code").asString()).isEqualTo("TWIN_SERVICE_UNAVAILABLE");
        assertThat(failed.path("error").path("retryable").asBoolean()).isTrue();
        assertThat(request("GET", savedResultPath, null, 200)).isEqualTo(savedReport);
        launchers.get("simulation-service").environment().put("AUTOMATIC_REEVALUATION_SERVICE_TOKEN", systemReadToken);
        restartOwned("simulation-service", false);
        String retryKey = UUID.randomUUID().toString();
        String retryJob = request("POST", jobs + autoJob + "/retry", "{}", 202, "Idempotency-Key", retryKey).path("jobId").asString();
        assertThat(request("POST", jobs + autoJob + "/retry", "{}", 200, "Idempotency-Key", retryKey).path("jobId").asString()).isEqualTo(retryJob);
        String result = awaitResult(retryJob);
        assertThat(jdbc.queryForObject("SELECT requested_by_user_id FROM simulation.simulation_job WHERE public_id=?", Long.class, autoJob)).isNull();
        assertThat(jdbc.queryForObject("SELECT requested_by_user_id FROM simulation.simulation_job WHERE public_id=?", Long.class, retryJob)).isNull();
        var automatic = request("GET", scope + "/simulation-results/" + result, null, 200);
        assertThat(automatic.path("resultKind").asString()).isEqualTo("REEVALUATED");
        assertThat(automatic.path("basis").path("twinVersion").asLong()).isEqualTo(twin);
        assertThat(request("GET", savedResultPath, null, 200)).isEqualTo(savedReport);
        await().atMost(Duration.ofSeconds(45)).pollInterval(Duration.ofMillis(500)).untilAsserted(() ->
                assertThat(request("GET", businessPath + "/alerts?type=SCENARIO_RISK_CHANGED", null, 200)
                        .path("content").size()).isEqualTo(1));
        System.out.println("AUTOMATIC_REEVALUATION_VERIFIED job=" + autoJob + " retry=" + retryJob + " result=" + result + " twin=" + twin + " actor=SYSTEM alerts=1 savedPreserved=true credentialFailureRecovered=true");
    }

    private String verifyFailureRecovery(String scenarioPath, String resultPath, JsonNode original, long expectedEndingBalance) throws Exception {
        long runsBefore = jdbc.queryForObject("select count(*) from simulation.simulation_run", Long.class);
        // Disable only execution signals on our process; intake still commits the real Job and Outbox.
        restartOwned("simulation-service", true);
        var accepted = request("POST", scenarioPath+"/reevaluate",
                "{\"trigger\":\"USER_REQUESTED\",\"expectedScenarioVersion\":3,\"expectedTwinVersion\":2,\"compareWithSaved\":true}",
                202, "Idempotency-Key", UUID.randomUUID().toString(), "X-Request-Id", "req-recovery355");
        String failedId = accepted.path("jobId").asString();
        String jobs = "/api/v1/businesses/"+businessPublic+"/jobs/";
        assertThat(request("GET", jobs+failedId, null, 200).path("status").asString()).isEqualTo("QUEUED");
        stopOwned("financial-service");
        restartOwned("simulation-service", false);
        await().atMost(Duration.ofSeconds(100)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
                assertThat(request("GET", jobs+failedId, null, 200).path("status").asString()).isEqualTo("FAILED"));
        var failed = request("GET", jobs+failedId, null, 200);
        assertThat(failed.path("error").path("retryable").asBoolean()).isTrue();
        assertThat(failed.path("error").path("code").asString()).isEqualTo("TWIN_SERVICE_UNAVAILABLE");
        assertThat(request("GET", resultPath, null, 200)).isEqualTo(original);
        assertThat(jdbc.queryForObject("select count(*) from simulation.simulation_run", Long.class)).isEqualTo(runsBefore);
        restartOwned("financial-service", false);
        String key = UUID.randomUUID().toString();
        var retried = request("POST", jobs+failedId+"/retry", "{}", 202,
                "Idempotency-Key", key, "X-Request-Id", "req-retry355");
        String retryId = retried.path("jobId").asString();
        assertThat(retryId).isNotBlank().isNotEqualTo(failedId);
        assertThat(request("POST", jobs+failedId+"/retry", "{}", 200, "Idempotency-Key", key)
                .path("jobId").asString()).isEqualTo(retryId);
        String recoveredResult = awaitResult(retryId);
        var recoveredJob = request("GET", jobs+retryId, null, 200);
        assertThat(recoveredJob.path("retryOfJobId").asString()).isEqualTo(failedId);
        assertThat(recoveredJob.path("scenarioVersion").asLong()).isEqualTo(3);
        assertThat(recoveredJob.path("twinVersion").asLong()).isEqualTo(2);
        assertThat(request("GET", scope+"/simulation-results/"+recoveredResult, null, 200)
                .path("summary").path("endingBalance").asLong()).isEqualTo(expectedEndingBalance);
        assertThat(jdbc.queryForObject("select count(*) from simulation.simulation_run", Long.class)).isEqualTo(runsBefore+1);
        assertThat(request("GET", resultPath, null, 200)).isEqualTo(original);
        assertThat(request("GET", jobs+failedId, null, 200).path("status").asString()).isEqualTo("FAILED");
        request("POST", jobs+retryId+"/retry", "{}", 409, "Idempotency-Key", UUID.randomUUID().toString());
        System.out.println("RECOVERY_PUBLIC_VERIFIED queuedRestart=true failure=TWIN_SERVICE_UNAVAILABLE previousResultPreserved=true retryIdempotent=true failed="
                +failedId+" retry="+retryId+" result="+recoveredResult);
        return recoveredResult;
    }

    private String awaitResult(String jobId) {
        String path="/api/v1/businesses/"+businessPublic+"/jobs/"+jobId;
        await().atMost(Duration.ofSeconds(100)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() ->
            assertThat(request("GET",path,null,200).path("status").asString()).isEqualTo("SUCCEEDED"));
        try { return request("GET",path,null,200).path("resultRef").path("id").asString(); }
        catch (Exception failure) { throw new IllegalStateException("Public Job read failed",failure); }
    }
    private JsonNode request(String method,String path,String body,int expected,String... headers) throws Exception {
        if(CAFE_AUTO_E2E && "PUT".equals(method) && path.endsWith("/assumptions"))
            throw new AssertionError("Automatic baseline acceptance must not submit user approval");
        var builder=HttpRequest.newBuilder(URI.create(base("gateway-api")+path)).timeout(Duration.ofSeconds(20));
        if(token!=null) builder.header("Authorization","Bearer "+token);
        if(headers.length>0) builder.headers(headers);
        builder.header("Content-Type","application/json").method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));
        var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString());
        lastHeaders=response.headers();
        // Success auth bodies contain tokens; never include them in diagnostic failures.
        assertThat(response.statusCode()).as(method+" "+path+" response="+(path.contains("/auth/")?"[auth body withheld]":response.body())).isEqualTo(expected);
        if(CAFE_AUTO_E2E && "GET".equals(method) && path.contains("/baseline?")) {
            var rates=java.util.regex.Pattern.compile("\"rate\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)").matcher(response.body());
            while(rates.find()) System.out.println("CAFE_AUTO_HTTP_RATE_TOKEN "+rates.group(1));
        }
        return response.statusCode()==204 ? json.nullNode() : json.readTree(response.body());
    }
    private String base(String module) { return "http://127.0.0.1:"+ports.get(module); }
    private static void loopbackPorts(GenericContainer<?> container) {
        container.withCreateContainerCmdModifier(command -> {
            var bindings = new com.github.dockerjava.api.model.Ports();
            for (var exposed : command.getExposedPorts())
                bindings.bind(exposed, com.github.dockerjava.api.model.Ports.Binding.bindIp("127.0.0.1"));
            command.getHostConfig().withPortBindings(bindings);
        });
    }
    private static int freePort() throws Exception { try(var socket=new ServerSocket(0,0,InetAddress.getLoopbackAddress())){return socket.getLocalPort();} }
    private static String pem(String type,byte[] der) {
        String text="-----BEGIN "+type+"-----\n"+Base64.getEncoder().encodeToString(der)+"\n-----END "+type+"-----";
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.US_ASCII));
    }
}
