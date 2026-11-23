package com.ssafy.apseogage.financial.importfile;

import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.common.error.*;
import com.ssafy.apseogage.financial.importfile.domain.*;
import com.ssafy.apseogage.financial.importfile.infrastructure.S3ImportObjectStorage;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;

class S3ImportObjectStorageTest {
    @Test void realSdkUsesConditionalPrivateObjectAndVersionPinnedRead() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        AtomicReference<String> writePath=new AtomicReference<>(),readPath=new AtomicReference<>(),condition=new AtomicReference<>();
        byte[] bytes="synthetic original".getBytes(StandardCharsets.UTF_8);
        server.createContext("/",exchange -> {
            if(exchange.getRequestMethod().equals("PUT")) {
                writePath.set(exchange.getRequestURI().getPath()); condition.set(exchange.getRequestHeaders().getFirst("If-None-Match"));
                exchange.getRequestBody().readAllBytes(); exchange.getResponseHeaders().set("x-amz-version-id","version-one");
                exchange.sendResponseHeaders(200,-1);
            } else {
                readPath.set(exchange.getRequestURI().toString()); exchange.sendResponseHeaders(200,bytes.length); exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        try(var client=client(server); var storage=new S3ImportObjectStorage(client,"synthetic-private")) {
            String location=storage.put(bytes,ImportDigest.bytes(bytes));
            assertThat(condition.get()).isEqualTo("*");
            assertThat(writePath.get()).startsWith("/synthetic-private/imports/");
            assertThat(location).endsWith("?versionId=version-one");
            assertThat(storage.read(location)).isEqualTo(bytes);
            assertThat(readPath.get()).contains("versionId=version-one");
        } finally { server.stop(0); }
    }
    @Test void rejectsOversizedHttpResponseBeforeReadingBody() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange -> { exchange.sendResponseHeaders(200,ImportObjectStorage.MAX_BYTES+1L); exchange.close(); }); server.start();
        try(var client=client(server);var storage=new S3ImportObjectStorage(client,"synthetic-private")) {
            DeliveryImportTransactionTest.assertCode(() -> storage.read("imports/00000000-0000-0000-0000-000000000000/"+"a".repeat(64)+".xlsx"),ErrorCode.FILE_TOO_LARGE);
        } finally { server.stop(0); }
    }
    @Test void sanitizesProviderErrorsAndRejectsForeignLocations() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/",exchange -> { byte[] error="<Error><Code>AccessDenied</Code><Message>private secret</Message></Error>".getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(403,error.length); exchange.getResponseBody().write(error); exchange.close(); }); server.start();
        try(var client=client(server);var storage=new S3ImportObjectStorage(client,"synthetic-private")) {
            assertThatThrownBy(() -> storage.put(new byte[]{1},ImportDigest.bytes(new byte[]{1}))).isInstanceOf(BusinessException.class).hasMessage(ErrorCode.SERVICE_UNAVAILABLE.message());
            DeliveryImportTransactionTest.assertCode(() -> storage.read("https://attacker/private"),ErrorCode.VALIDATION_ERROR);
        } finally { server.stop(0); }
    }
    @Test void missingConfigurationFailsClosedWithoutFallback() {
        try(var storage=new S3ImportObjectStorage("","",true,"ap-northeast-2")) {
            DeliveryImportTransactionTest.assertCode(() -> storage.put(new byte[]{1},"hash"),ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
    private static S3Client client(HttpServer server) { return S3Client.builder().endpointOverride(URI.create("http://127.0.0.1:"+server.getAddress().getPort())).forcePathStyle(true).region(Region.AP_NORTHEAST_2).credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("synthetic-key","synthetic-secret"))).httpClientBuilder(UrlConnectionHttpClient.builder()).build(); }
}
