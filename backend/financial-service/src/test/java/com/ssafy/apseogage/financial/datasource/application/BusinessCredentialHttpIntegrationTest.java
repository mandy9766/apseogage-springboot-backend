package com.ssafy.apseogage.financial.datasource.application;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.PostgresTestSupport;
import com.ssafy.apseogage.financial.RedisTestSupport;
import com.ssafy.apseogage.financial.datasource.infrastructure.ProviderBusinessBinding;
import com.ssafy.apseogage.financial.integration.domain.ProviderCode;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.*;
import tools.jackson.databind.ObjectMapper;

/** Real local HTTP + PostgreSQL + Redis; provider is a synthetic loopback server, never SSAFY. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
 "apseogage.integration.financial.adapter=real",
 "apseogage.integration.financial.ssafy.api-key=synthetic-app-key",
 "apseogage.integration.financial.ssafy.user-key=forbidden-global-key",
 "apseogage.integration.account-token-secret=synthetic-only-test-account-token-secret-234"})
@ActiveProfiles("test") @Import({PostgresTestSupport.class,RedisTestSupport.class})
class BusinessCredentialHttpIntegrationTest {
 static final ObjectMapper json=new ObjectMapper();
 static final CopyOnWriteArrayList<String> memberIds=new CopyOnWriteArrayList<>(), accountKeys=new CopyOnWriteArrayList<>();
 static final HttpServer provider=startProvider();
 static final String ONE="biz_01K00000000000000000003001", TWO="biz_01K00000000000000000003002";
 @LocalServerPort int port;
 @Autowired StringRedisTemplate redis;
 @Autowired ProviderCredentialResolver credentials;
 @Autowired ProviderBusinessBinding bindings;
 @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
 final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
 @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
  registry.add("apseogage.integration.financial.ssafy.base-url",()->"http://127.0.0.1:"+provider.getAddress().getPort());
 }
 @AfterAll static void close() {provider.stop(0);}
 static HttpServer startProvider() {
  try {
   var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   server.createContext("/",exchange->{
    var input=json.readTree(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
    String body;
    if(exchange.getRequestURI().getPath().equals("/member/search")) {
     String id=input.path("userId").asText(); memberIds.add(id);
     body=json.writeValueAsString(java.util.Map.of("userId",id,"userKey","key-"+id));
    } else if(exchange.getRequestURI().getPath().endsWith("openAccountAuth")) {
     body="{\"Header\":{\"responseCode\":\"H0000\"},\"REC\":{\"transactionUniqueNo\":\"synthetic-deposit\"}}";
    } else if(exchange.getRequestURI().getPath().endsWith("checkAuthCode")) {
     body="0000".equals(input.path("authCode").asText()) ? "{\"Header\":{\"responseCode\":\"A1088\",\"responseMessage\":\"mismatch\"}}" : "{\"Header\":{\"responseCode\":\"H0000\"},\"REC\":{\"status\":\"SUCCESS\",\"transactionUniqueNo\":\"synthetic-deposit\"}}";
    } else {
     String key=input.path("Header").path("userKey").asText(); accountKeys.add(key);
     boolean first=key.equals("key-"+ONE+"@apseogage.local");
     String number=first?"123456781001":"123456782002";
     body="{\"Header\":{\"responseCode\":\"H0000\"},\"REC\":[{\"bankCode\":\"004\",\"bankName\":\"Test Bank\",\"accountNo\":\""+number+"\",\"accountTypeCode\":\"1\",\"accountBalance\":\"1000\",\"accountCreatedDate\":\"20250101\",\"lastTransactionDate\":\"20260917\",\"currency\":\"KRW\"}]}";
    }
    byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type","application/json");
    exchange.sendResponseHeaders(200,bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
   }); server.start();return server;
  } catch(Exception e) {throw new IllegalStateException(e);}
 }
 HttpResponse<String> accounts(long id,String publicId) throws Exception {
  var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/internal/bank-accounts?provider=SSAFY_FINANCE"))
   .header("X-User-Id","5").header("X-Business-Id",Long.toString(id))
   .header("X-Internal-Caller","gateway-api").header("X-Request-Id","req-business234");
  if(publicId!=null)req.header("X-Business-Public-Id",publicId);
  return http.send(req.GET().build(),HttpResponse.BodyHandlers.ofString());
 }
 @Test void twoBusinessesAndRedisEvictionKeepProviderIdentity() throws Exception {
  var first=accounts(3001,ONE);var second=accounts(3002,TWO);
  assertThat(first.statusCode()).isEqualTo(200);assertThat(second.statusCode()).isEqualTo(200);
  assertThat(first.body()).contains("1001").doesNotContain("123456781001","key-","forbidden-global-key");
  assertThat(second.body()).contains("2002").doesNotContain("123456782002","key-");
  assertThat(json.readTree(first.body()).path("accounts").get(0).path("accountId").asText())
   .isNotEqualTo(json.readTree(second.body()).path("accounts").get(0).path("accountId").asText());
  redis.delete("financial:ssafy:userkey:v1:"+ONE);
  // Worker resolves from numeric id alone after request context and cache are gone.
  assertThat(credentials.resolve(3001,ProviderCode.SSAFY_FINANCE).userKey().reveal()).isEqualTo("key-"+ONE+"@apseogage.local");
  assertThat(memberIds.stream().filter(id->id.equals(ONE+"@apseogage.local")).count()).isEqualTo(2);
  assertThat(accountKeys).contains("key-"+ONE+"@apseogage.local","key-"+TWO+"@apseogage.local").doesNotContain("forbidden-global-key");
  int calls=accountKeys.size();
  assertThat(accounts(3001,TWO).statusCode()).isEqualTo(401);
  assertThat(accounts(3001,null).statusCode()).isEqualTo(401);
  assertThat(accountKeys).hasSize(calls);
  assertThat(bindings.require(3001).publicId()).isEqualTo(ONE);
 }
 HttpResponse<String> post(String path,String body,String publicId,long id) throws Exception {
  return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/internal"+path))
   .header("X-User-Id","5").header("X-Business-Id",Long.toString(id))
   .header("X-Business-Public-Id",publicId).header("X-Internal-Caller","gateway-api")
   .header("X-Request-Id","req-business234").header("Idempotency-Key",java.util.UUID.randomUUID().toString())
   .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
 }
 @Test void realModeOwnershipAndConnectionStoreOnlyBusinessIdentity() throws Exception {
  String publicId="biz_01K00000000000000000003003";
  String accountId=json.readTree(accounts(3003,publicId).body()).path("accounts").get(0).path("accountId").asText();
  var started=post("/bank-account-verifications",json.writeValueAsString(java.util.Map.of("provider","SSAFY_FINANCE","adapterMode","REAL","accountId",accountId)),publicId,3003);
  assertThat(started.statusCode()).as(started.body()).isEqualTo(201);
  String verificationId=json.readTree(started.body()).path("verificationId").asText();
  var mismatch=post("/bank-account-verifications/"+verificationId+"/verify","{\"verificationCode\":\"0000\"}",publicId,3003);
  assertThat(mismatch.statusCode()).isEqualTo(422);
  assertThat(mismatch.body()).contains("attemptsRemaining");
  var verified=post("/bank-account-verifications/"+verificationId+"/verify","{\"verificationCode\":\"1234\"}",publicId,3003);
  assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
  var connected=post("/data-sources",json.writeValueAsString(java.util.Map.of("type","BANK_ACCOUNT","adapterMode","REAL","provider","SSAFY_FINANCE","ownershipVerificationId",verificationId)),publicId,3003);
  assertThat(connected.statusCode()).as(connected.body()).isEqualTo(201);
  assertThat(connected.body()).doesNotContain("userKey","credentialRef","123456782002");
  String sourceId=json.readTree(connected.body()).path("dataSourceId").asText();
  assertThat(jdbc.queryForObject("SELECT credential_ref FROM financial.data_source WHERE business_id=? AND public_id=?",String.class,3003,sourceId))
    .isEqualTo("ssafy-business:"+publicId);
 }
}
