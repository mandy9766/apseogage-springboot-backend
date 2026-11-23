package com.ssafy.apseogage.financial.sync.application;

import com.ssafy.apseogage.financial.common.error.BusinessException;
import com.ssafy.apseogage.financial.common.error.ErrorCode;
import com.ssafy.apseogage.financial.sync.application.SyncJobStatusView.SiblingSnapshot;
import com.ssafy.apseogage.financial.sync.domain.OperationScope;
import com.ssafy.apseogage.financial.sync.domain.StageProgress;
import com.ssafy.apseogage.financial.sync.domain.SyncJobStatus;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteEntity;
import com.ssafy.apseogage.financial.sync.infrastructure.SyncJobWriteRepository;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * 수집 Job 상태 조회 — {@code /internal/sync-jobs/{jobId}} 의 읽기 모델.
 *
 * <h2>이것은 JOB-01 이 아니다</h2>
 * 공개 {@code GET /businesses/{businessId}/jobs/{jobId}} 는 최태선 소유이고 gateway 가 위임한다.
 * 여기는 <b>Financial 내부 조회</b>라 계약을 건드리지 않고 필요한 필드를 실을 수 있다.
 * 그중 무엇을 공개로 올릴지는 JOB-01 소유자가 정한다 (OI-043).
 *
 * <h2>격리</h2>
 * 조회도 예외가 아니다. {@code businessId} 없이 도는 경로를 만들지 않고, 타 사업장 Job 은
 * <b>존재 여부도 숨겨</b> {@code 404} 로 답한다 — {@code 403} 을 내면 그 ID 가 있다는 것을
 * 알려주는 셈이다.
 */
@Service
public class SyncJobStatusService {

	private static final Logger log = LoggerFactory.getLogger(SyncJobStatusService.class);

	private final SyncJobWriteRepository jobs;
	private final ObjectMapper objectMapper;

	public SyncJobStatusService(SyncJobWriteRepository jobs, ObjectMapper objectMapper) {
		this.jobs = jobs;
		this.objectMapper = objectMapper;
	}

	/**
	 * 형제 전체를 합친 상태.
	 *
	 * <p><b>조회는 한 번이다.</b> "Job 을 찾고 → 그 키로 형제를 찾는다" 로 나누면 두 조회 사이에
	 * 상태가 바뀌어 서로 모순된 집계가 나간다.
	 *
	 * <p>{@code readOnly} 트랜잭션으로 감싼다 — 한 statement 라 격리 때문은 아니고,
	 * 읽기 전용임을 드라이버·JPA 에 알려 flush 를 건너뛰게 하려는 것이다.
	 *
	 * @throws BusinessException 없는 id 이거나 타 사업장 Job 이면 {@code 404}
	 */
	@Transactional(readOnly = true)
	public SyncJobStatusView find(long businessId, String jobPublicId) {
		List<SyncJobWriteEntity> siblings = jobs.findSiblingsOf(businessId, jobPublicId);
		if (siblings.isEmpty()) {
			throw new BusinessException(ErrorCode.JOB_NOT_FOUND);
		}
		return SyncJobStatusView.of(jobPublicId, siblings.stream().map(this::snapshot).toList());
	}

	private SiblingSnapshot snapshot(SyncJobWriteEntity job) {
		SyncJobStatus status = SyncJobStatus.fromStorage(job.status().name())
				.orElse(job.status());
		return new SiblingSnapshot(
				job.publicId(),
				job.jobType(),
				new OperationScope(job.operationScope()),
				status,
				SyncJobStatusView.partialFrom(status, stageProgress(job)),
				job.processedCount(),
				job.errorCode(),
				// 재시도 여지는 행의 max_retries 가 기준이다. 상한값을 여기서 알 필요가 없다 —
				// 재큐·실패 SQL 이 쓰는 것과 같은 두 값을 그대로 비교한다.
				job.attemptNo() < job.maxRetries(),
				job.requestedAt(),
				job.completedAt());
	}

	/**
	 * {@code stage_progress} 를 도메인 값으로 되돌린다.
	 *
	 * <p>실패하면 {@link Optional#empty()} 다. 조회 하나가 이 값 때문에 {@code 500} 이 되면
	 * 안 된다 — <b>부가 정보</b>이고 상태 집계는 컬럼만으로 이미 나온다.
	 *
	 * <p>컬럼이 {@code jsonb} 라 <b>깨진 텍스트는 애초에 저장되지 않는다.</b> 여기서 막는 것은
	 * 모양이 어긋나는 경우다 — {@code StageProgress} 의 필드가 바뀐 뒤 옛 행을 읽거나,
	 * 도메인 검증({@code SliceOutcome} 의 compact constructor)에 걸리는 값이 들어 있는 경우.
	 */
	private Optional<StageProgress> stageProgress(SyncJobWriteEntity job) {
		String raw = job.stageProgress();
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		try {
			return Optional.of(objectMapper.readValue(raw, StageProgress.class));
		} catch (RuntimeException malformed) {
			log.warn("stage_progress 를 읽지 못했다 — 부분 수집 여부를 알 수 없다고 답한다 jobId={}",
					job.publicId(), malformed);
			return Optional.empty();
		}
	}
}
