package com.ssafy.apseogage.financial.pattern.domain;

import java.util.List;
import java.util.Objects;

/**
 * 수취인 묶기 결과 (FR-NORM-007).
 *
 * <p>{@code candidates} 는 ① 이 만든 <b>전체 목록 그대로</b>다. 묶인 것을 빼지 않는다.
 * {@code clusters} 는 그 위에 얹은 관점이며 {@link PayeeCluster#members()} 로 원본을
 * 가리킨다.
 *
 * <h2>왜 빼지 않는가</h2>
 * 묶음은 오탐일 수 있다 — 5 일에 나가는 임대료와 공과금도 "같은 날 2 명"이다.
 * 여기서 상대방별 후보를 지워버리면 사용자가 묶음을 거절했을 때 되돌릴 것이 없다.
 * 무엇을 저장할지는 2 층이 급여로 판정한 뒤 결정한다.
 *
 * @param candidates ① 의 후보 전체. {@link CandidateKey} 순서
 * @param clusters   같은 날 여러 수취인 묶음. {@link PayeeClusterKey} 순서. 없으면 빈 목록
 */
public record ClusteringResult(
		List<DetectedCandidate> candidates,
		List<PayeeCluster> clusters) {

	public ClusteringResult {
		Objects.requireNonNull(candidates, "candidates");
		Objects.requireNonNull(clusters, "clusters");
		candidates = List.copyOf(candidates);
		clusters = List.copyOf(clusters);
	}

	/** 묶음에 속하지 않은 후보. 화면이 상대방별로 보여줄 대상이다. */
	public List<DetectedCandidate> unclustered() {
		List<CandidateKey> clustered = clusters.stream()
				.flatMap(cluster -> cluster.members().stream())
				.map(DetectedCandidate::key)
				.toList();
		return candidates.stream()
				.filter(candidate -> !clustered.contains(candidate.key()))
				.toList();
	}
}
