package com.ssafy.apseogage.auth.business.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ssafy.apseogage.auth.PostgresTestSupport;
import com.ssafy.apseogage.auth.auth.application.AuthenticatedSession;
import com.ssafy.apseogage.auth.auth.application.LocalAuthService;
import com.ssafy.apseogage.auth.auth.infrastructure.AppUserRepository;
import com.ssafy.apseogage.auth.business.domain.Industry;
import com.ssafy.apseogage.auth.business.domain.MemberRole;
import com.ssafy.apseogage.auth.common.error.BusinessException;
import com.ssafy.apseogage.auth.common.error.ErrorCode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

/**
 * 사업장 API 가 실제 PostgreSQL 에 남기는 것 (BIZ-01~04).
 *
 * <p>{@code @Transactional} 을 붙이지 않는다. 동시 생성 테스트가 실제 커밋을 봐야 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class BusinessPersistenceTest {

	private static final String PASSWORD = "Example!2026";

	@Autowired
	private BusinessService businessService;
	@Autowired
	private LocalAuthService localAuthService;
	@Autowired
	private AppUserRepository userRepository;

	@Test
	@DisplayName("첫 사업장은 대표로 만들어지고 소유자 권한이 함께 생긴다")
	void firstBusinessBecomesPrimaryWithOwnerMembership() {
		long userId = newUser();

		BusinessCreation creation = businessService.create(
				userId, UUID.randomUUID(), " 로컬카페 역삼점 ", "CAFE", 3_000_000L,
				LocalDate.of(2024, 3, 2));

		assertThat(creation.created()).isTrue();
		assertThat(creation.business().businessId()).startsWith("biz_");
		// 앞뒤 공백은 저장 전에 없앤다.
		assertThat(creation.business().name()).isEqualTo("로컬카페 역삼점");
		assertThat(creation.business().minimumReserveAmount()).isEqualTo(3_000_000L);
		assertThat(creation.business().openedOn()).isEqualTo(LocalDate.of(2024, 3, 2));
		// Twin 은 Financial 소관이라 아직 비어 있다.
		assertThat(creation.business().twinVersion()).isNull();

		var listed = businessService.list(userId, PageRequest.of(0, 20)).getContent();
		assertThat(listed).singleElement()
				.extracting(BusinessSummary::role).isEqualTo(MemberRole.OWNER);
	}

	@Test
	@DisplayName("두 번째 사업장은 대표를 덮어쓰지 않는다")
	void secondBusinessDoesNotStealPrimary() {
		long userId = newUser();
		businessService.create(userId, UUID.randomUUID(), "1호점", "CAFE", 1_000_000L, null);

		BusinessCreation second = businessService.create(
				userId, UUID.randomUUID(), "2호점", "BAKERY", 2_000_000L, null);

		assertThat(second.created()).isTrue();
		assertThat(businessService.list(userId, PageRequest.of(0, 20)).getTotalElements())
				.isEqualTo(2);
	}

	@Test
	@DisplayName("같은 Idempotency-Key 재요청은 새 사업장을 만들지 않는다")
	void sameIdempotencyKeyReturnsTheSameBusiness() {
		long userId = newUser();
		UUID key = UUID.randomUUID();

		BusinessCreation first = businessService.create(
				userId, key, "로컬카페", "CAFE", 3_000_000L, null);
		BusinessCreation replay = businessService.create(
				userId, key, "로컬카페", "CAFE", 3_000_000L, null);

		assertThat(first.created()).isTrue();
		assertThat(replay.created()).isFalse();
		assertThat(replay.business().businessId()).isEqualTo(first.business().businessId());
		assertThat(businessService.list(userId, PageRequest.of(0, 20)).getTotalElements())
				.isEqualTo(1);
	}

	@Test
	@DisplayName("같은 키에 다른 본문이면 409 다")
	void sameKeyWithDifferentBodyIsRejected() {
		long userId = newUser();
		UUID key = UUID.randomUUID();
		businessService.create(userId, key, "로컬카페", "CAFE", 3_000_000L, null);

		assertThatThrownBy(() -> businessService.create(
				userId, key, "다른이름", "CAFE", 3_000_000L, null))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED);
	}

	@Test
	@DisplayName("타 사용자의 사업장은 404 다 — 403 은 존재를 알려준다")
	void othersBusinessIsNotFound() {
		long owner = newUser();
		long stranger = newUser();
		String businessId = businessService
				.create(owner, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null)
				.business().businessId();

		assertThatThrownBy(() -> businessService.read(stranger, businessId))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
		assertThat(businessService.list(stranger, PageRequest.of(0, 20)).getTotalElements())
				.isZero();
	}

	@Test
	@DisplayName("수정은 If-Match 가 맞아야 하고 버전이 올라간다")
	void updateRequiresMatchingVersion() {
		long userId = newUser();
		BusinessView created = businessService
				.create(userId, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null)
				.business();

		BusinessView updated = businessService.update(
				userId, created.businessId(), created.version(), null, null, 4_000_000L);

		assertThat(updated.minimumReserveAmount()).isEqualTo(4_000_000L);
		assertThat(updated.version()).isGreaterThan(created.version());
		// 바꾸지 않은 값은 그대로다.
		assertThat(updated.name()).isEqualTo("로컬카페");
		assertThat(updated.industry()).isEqualTo(Industry.CAFE);
	}

	@Test
	@DisplayName("오래된 If-Match 는 409 VERSION_CONFLICT 다")
	void staleVersionIsRejected() {
		long userId = newUser();
		BusinessView created = businessService
				.create(userId, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null)
				.business();
		businessService.update(
				userId, created.businessId(), created.version(), null, null, 4_000_000L);

		assertThatThrownBy(() -> businessService.update(
				userId, created.businessId(), created.version(), null, null, 5_000_000L))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VERSION_CONFLICT);
	}

	@Test
	@DisplayName("변경 항목을 하나도 보내지 않으면 400 이다")
	void updateWithNoFieldsIsRejected() {
		long userId = newUser();
		BusinessView created = businessService
				.create(userId, UUID.randomUUID(), "로컬카페", "CAFE", 3_000_000L, null)
				.business();

		assertThatThrownBy(() -> businessService.update(
				userId, created.businessId(), created.version(), null, null, null))
				.isInstanceOf(BusinessException.class)
				.extracting(error -> ((BusinessException) error).errorCode())
				.isEqualTo(ErrorCode.VALIDATION_ERROR);
	}

	/** {@code business_one_primary_uq} 는 부분 UNIQUE 라 대표 둘을 허용하지 않는다. */
	@Test
	@DisplayName("첫 사업장 동시 생성 2건이 대표 제약에 함께 걸리지 않는다")
	void concurrentFirstBusinessCreationDoesNotCollideOnPrimary() throws Exception {
		long userId = newUser();

		List<BusinessCreation> results = runTogether(
				() -> businessService.create(
						userId, UUID.randomUUID(), "1호점", "CAFE", 1_000_000L, null),
				() -> businessService.create(
						userId, UUID.randomUUID(), "2호점", "BAKERY", 2_000_000L, null));

		assertThat(results).allMatch(BusinessCreation::created);
		assertThat(businessService.list(userId, PageRequest.of(0, 20)).getTotalElements())
				.isEqualTo(2);
	}

	private long newUser() {
		AuthenticatedSession session = localAuthService.signup(
				"owner-" + UUID.randomUUID() + "@example.com", PASSWORD, "김사장", true);
		return userRepository.findByPublicId(session.userId().value())
				.orElseThrow()
				.internalId();
	}

	private static List<BusinessCreation> runTogether(
			Callable<BusinessCreation> first, Callable<BusinessCreation> second)
			throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var firstFuture = executor.submit(() -> runWhenReleased(first, ready, start));
			var secondFuture = executor.submit(() -> runWhenReleased(second, ready, start));
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			return List.of(firstFuture.get(20, TimeUnit.SECONDS),
					secondFuture.get(20, TimeUnit.SECONDS));
		}
	}

	private static BusinessCreation runWhenReleased(
			Callable<BusinessCreation> call, CountDownLatch ready, CountDownLatch start)
			throws Exception {
		ready.countDown();
		assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
		return call.call();
	}
}
