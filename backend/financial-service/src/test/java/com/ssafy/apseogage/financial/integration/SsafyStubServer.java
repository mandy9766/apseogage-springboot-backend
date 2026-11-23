package com.ssafy.apseogage.financial.integration;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SSAFY 금융망 API 흉내 서버.
 *
 * <p>real Adapter 를 <b>키 없이도</b> 돌려보기 위한 것이다. 계약 테스트가 개발자 개인의
 * 자격증명에 의존하면 CI 에서 돌지 않고, 돌지 않는 테스트는 곧 없는 테스트다.
 *
 * <p>JDK 내장 {@code com.sun.net.httpserver} 를 쓴다 — WireMock 의존성을 늘리지 않는다.
 *
 * <p>여기 담기는 응답은 <b>우리가 만든 것</b>이지 제공자 원문 덤프가 아니다.
 * 실제 응답으로만 알 수 있는 것(채번 범위, 실제 반환 최소 날짜 등)은 이 서버로 검증할 수 없고,
 * {@code SsafyFinancePoCTest} 가 실호출로 확인한다.
 */
final class SsafyStubServer implements AutoCloseable {

	private final HttpServer server;
	private final Map<String, String> responses = new HashMap<>();
	private final List<String> requestBodies = new ArrayList<>();

	private SsafyStubServer(HttpServer server) {
		this.server = server;
	}

	static SsafyStubServer start() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			SsafyStubServer stub = new SsafyStubServer(server);
			server.createContext("/", stub::handle);
			server.start();
			return stub;
		}
		catch (IOException e) {
			throw new IllegalStateException("스텁 서버를 띄우지 못했다", e);
		}
	}

	/** @param path {@code /ssafy/api/v1} 이후 경로 */
	void respond(String path, String json) {
		responses.put(path, json);
	}

	String baseUrl() {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/ssafy/api/v1";
	}

	/** 마스킹 검증에 쓴다 — 요청 본문에 무엇이 실려 나갔는지 본다. */
	List<String> requestBodies() {
		return List.copyOf(requestBodies);
	}

	private void handle(HttpExchange exchange) throws IOException {
		try (InputStream body = exchange.getRequestBody()) {
			requestBodies.add(new String(body.readAllBytes(), StandardCharsets.UTF_8));
		}

		String path = exchange.getRequestURI().getPath().replaceFirst("^/ssafy/api/v1", "");
		String json = responses.get(path);
		if (json == null) {
			json = """
					{"Header":{"responseCode":"Q1000","responseMessage":"스텁에 등록되지 않은 경로: %s"}}"""
					.formatted(path);
		}

		byte[] payload = json.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
		exchange.sendResponseHeaders(200, payload.length);
		exchange.getResponseBody().write(payload);
		exchange.close();
	}

	@Override
	public void close() {
		server.stop(0);
	}
}
