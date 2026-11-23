package com.ssafy.apseogage.financial.datasource.presentation;

import com.ssafy.apseogage.financial.datasource.application.DataSourceView;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * DS-01 {@code sources[]} · DS-03 응답 한 건.
 *
 * <h2>내부 PK 를 담지 않는다</h2>
 * 필드가 {@code dataSourceId}(= {@code public_id})뿐이고 {@code Long dataSourceId}(내부 PK)를
 * 받는 경로가 없다. 그것을 필드별 단정이 아니라 <b>JSON 전체를 훑는 검사</b>로 고정한다 —
 * 필드를 하나씩 단정하면 나중에 필드가 늘 때 빠진다
 * ({@code DataSourceControllerTest.responseCarriesNoInternalIdentifiers}).
 *
 * <h2>시각에 offset 을 붙인다</h2>
 * {@link OffsetDateTime} 으로 내린다. {@code Instant} 를 그대로 직렬화하면 {@code Z} 로
 * 나가고, 클라이언트가 자기 타임존으로 해석해 <b>9시간 어긋난 날짜</b>를 보여준다
 * (공통규약 §5).
 *
 * @param seedVersion {@code adapterMode=MOCK} 일 때만 값이 있다
 * @param accountNumberMasked 마스킹 값만. 원문이 담기는 경로가 없다 (NFR-006)
 * @param recentSyncJobs DS-03 만 채운다. DS-01 은 {@code null} 로 두어 응답에서 빠진다
 */
public record DataSourceResponse(
		String dataSourceId,
		String type,
		String status,
		String adapterMode,
		String seedVersion,
		String displayName,
		String accountNumberMasked,
		Long currentBalance,
		LocalDate collectedFrom,
		LocalDate collectedTo,
		List<GapResponse> collectionGaps,
		long transactionCount,
		OffsetDateTime lastSucceededAt,
		ErrorResponse error,
		List<SyncJobResponse> recentSyncJobs) {

	/** 전 구간 KST (공통규약 §5). */
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	/** DS-01 — 최근 이력을 담지 않는다. */
	public static DataSourceResponse listItem(DataSourceView view) {
		return of(view, null);
	}

	/** DS-03 — 최근 이력을 담는다. */
	public static DataSourceResponse detail(DataSourceView view) {
		return of(view, view.recentSyncJobs().stream().map(SyncJobResponse::of).toList());
	}

	private static DataSourceResponse of(DataSourceView view, List<SyncJobResponse> jobs) {
		return new DataSourceResponse(
				view.dataSourceId(),
				view.type().name(),
				view.status().name(),
				view.adapterMode().name(),
				view.seedVersion(),
				view.displayName(),
				view.accountNumberMasked(),
				view.currentBalance(),
				view.collectedFrom(),
				view.collectedTo(),
				view.collectionGaps().stream().map(GapResponse::of).toList(),
				view.transactionCount(),
				offset(view.lastSucceededAt()),
				ErrorResponse.of(view.error()),
				jobs);
	}

	static OffsetDateTime offset(java.time.Instant instant) {
		return instant == null ? null : instant.atZone(KST).toOffsetDateTime();
	}

	/** 확보하지 못한 기간. {@code reason} 은 {@code PROVIDER_LIMIT} 또는 {@code CONNECTION_FAILED} 다. */
	public record GapResponse(LocalDate from, LocalDate to, String reason) {

		static GapResponse of(com.ssafy.apseogage.financial.datasource.domain.CollectionGap gap) {
			return new GapResponse(gap.from(), gap.to(), gap.reason().name());
		}
	}

	/** 실패 원인. 정상이면 이 객체 자체가 {@code null} 이다. */
	public record ErrorResponse(String code, String message, String hint) {

		static ErrorResponse of(DataSourceView.SourceError error) {
			return error == null ? null
					: new ErrorResponse(error.code(), error.message(), error.hint());
		}
	}

	/** DS-03 {@code recentSyncJobs[]} 한 건. */
	public record SyncJobResponse(
			String jobId,
			String type,
			String status,
			long processedCount,
			OffsetDateTime finishedAt) {

		static SyncJobResponse of(DataSourceView.SyncJobView job) {
			return new SyncJobResponse(job.jobId(), job.type(), job.status(),
					job.processedCount(), offset(job.finishedAt()));
		}
	}
}
