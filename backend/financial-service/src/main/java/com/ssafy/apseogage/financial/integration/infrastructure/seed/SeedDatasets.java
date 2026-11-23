package com.ssafy.apseogage.financial.integration.infrastructure.seed;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 픽스처를 한 번 읽어 두고 사업장별 조회 뷰를 만들어 준다.
 *
 * <p>파일 읽기와 해시 검증은 <b>기동 시 한 번</b>이다. 조회할 때마다 다시 읽으면
 * 검증 비용이 매 호출에 붙고, 파일이 도중에 바뀌면 같은 요청이 다른 답을 낸다.
 *
 * <p>예전 구현은 여기서 {@code Clock} 을 받아 "지난달 말일" 을 기준월로 잡았다.
 * 그래서 날짜가 바뀌면 12개월 창이 밀리고 골든 정답이 성립하지 않았다.
 * 지금은 기간이 {@code manifest.json} 에 고정돼 있어 시계가 필요 없다 (NFR-001).
 */
public class SeedDatasets {

	private final SeedFixture fixture;
	private final Map<Long, SeedDataset> bound = new ConcurrentHashMap<>();

	public SeedDatasets(SeedFixture fixture) {
		this.fixture = fixture;
	}

	/** 기본 경로 — 빌드가 {@code infra/seed/} 를 복사해 둔 classpath. */
	public static SeedDatasets fromClasspath() {
		return new SeedDatasets(SeedFixtureLoader.fromClasspath());
	}

	/** 운영·시연 환경에서 픽스처 위치를 밖으로 뺄 때 쓴다. 해시 검증은 똑같이 적용된다. */
	public static SeedDatasets fromDirectory(Path directory, String seedVersion) {
		return new SeedDatasets(SeedFixtureLoader.fromDirectory(directory, seedVersion));
	}

	public SeedDataset forBusiness(Long businessId) {
		if (businessId == null) {
			throw new IllegalArgumentException("businessId 는 필수다 — Seed 는 사업장에 묶여서만 조회된다");
		}
		return bound.computeIfAbsent(businessId, id -> new SeedDataset(fixture, id));
	}

	public String seedVersion() {
		return fixture.seedVersion();
	}

	public SeedFixture fixture() {
		return fixture;
	}
}
