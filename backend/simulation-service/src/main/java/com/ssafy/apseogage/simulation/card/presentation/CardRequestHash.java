package com.ssafy.apseogage.simulation.card.presentation;

import com.ssafy.apseogage.simulation.common.error.BusinessException;
import com.ssafy.apseogage.simulation.common.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * CARD-02 요청 본문의 정규화 해시 (S15P21A308-300, Spec 결정 ⑧).
 *
 * <p>같은 {@code Idempotency-Key} 에 <b>다른 본문</b>이 왔는지만 가린다. 같은 본문의 재시도는
 * 기존 카드를 200 으로 받고, 다른 본문이면 {@code 409 IDEMPOTENCY_KEY_REUSED} 다.
 *
 * <p><b>재료에 {@code expectedVersion}/{@code If-Match} 를 넣지 않는다.</b> 넣으면 201 을 못 받아
 * 화면을 새로 읽고 재시도한 요청 — 멱등성이 실제로 필요한 바로 그 경로 — 이 "다른 본문" 으로
 * 판정돼 409 가 난다. {@code SimulationJobIntake} 도 같은 이유로 추적 ID·토큰을 재료에서 뺐다.
 *
 * <p>모든 깊이에서 키를 정렬한다 — 필드 순서 같은 의미 없는 차이가 "다른 요청" 이 되면 안 된다
 * ({@code SimulationJobIntake.canonicalJson} 과 같은 방식).
 */
final class CardRequestHash {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private CardRequestHash() {
	}

	static String of(CardCreateRequest request) {
		return sha256(canonical(request));
	}

	private static String canonical(CardCreateRequest request) {
		try {
			return JSON.writeValueAsString(sortDeep(JSON.convertValue(request, Map.class)));
		} catch (RuntimeException malformed) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR);
		}
	}

	private static Object sortDeep(Object value) {
		if (value instanceof Map<?, ?> map) {
			SortedMap<String, Object> sorted = new TreeMap<>();
			map.forEach((k, v) -> sorted.put(String.valueOf(k), sortDeep(v)));
			return sorted;
		}
		if (value instanceof Iterable<?> list) {
			List<Object> out = new ArrayList<>();
			list.forEach(v -> out.add(sortDeep(v)));
			return out;
		}
		return value;
	}

	private static String sha256(String canonical) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException impossible) {
			throw new IllegalStateException("SHA-256 은 모든 JVM 에 있다", impossible);
		}
	}
}
