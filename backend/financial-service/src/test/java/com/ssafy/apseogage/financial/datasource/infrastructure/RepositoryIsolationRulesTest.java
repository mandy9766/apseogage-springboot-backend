package com.ssafy.apseogage.financial.datasource.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.Repository;

/**
 * <b>모든 조회가 {@code businessId} 로 격리된다</b>를 규율이 아니라 테스트로 강제한다.
 *
 * <h2>왜 필요한가</h2>
 * "빠뜨린 호출이 조용히 남의 데이터를 본다" 는 것이 이 규칙의 요지다. 조용하다는 것이
 * 문제다 — 격리를 빠뜨린 쿼리는 예외를 던지지 않고 <b>정상 응답으로 남의 사업장 데이터를
 * 돌려준다.</b> 리뷰에서 놓치면 발견되는 시점이 사고 시점이다.
 *
 * <h2>왜 ArchUnit 이 아니라 리플렉션인가</h2>
 * 규칙의 핵심이 <b>파라미터 이름</b>({@code businessId})인데 ArchUnit 의
 * {@code JavaParameter} 는 이름을 노출하지 않는다 (타입과 인덱스만 준다). 타입은 전부
 * {@code long} 이라 구분이 안 된다.
 *
 * <p>Spring Boot Gradle 플러그인이 {@code -parameters} 를 켜 두어 파라미터 이름이
 * 바이트코드에 남으므로 리플렉션으로는 읽을 수 있다. 그래서 규칙 자체는 리플렉션으로
 * 검사하고, <b>"그 전제가 유지되는가"</b>({@code -parameters} 가 켜져 있는가)를 별도
 * 테스트로 고정한다 — 전제가 조용히 깨지면 이 검사가 통째로 무력해지기 때문이다.
 *
 * <p>ArchUnit 은 다른 한 겹에 쓴다 — {@code JpaRepository} 상속 금지.
 */
class RepositoryIsolationRulesTest {

	private static final String PACKAGE = "com.ssafy.apseogage.financial.datasource.infrastructure";

	private static final String SCOPE_PARAMETER = "businessId";

	/**
	 * 격리 파라미터가 필요 없는 메서드.
	 *
	 * <p>{@code save} 는 엔티티가 {@code businessId} 를 들고 있으므로 시그니처에 또 받을
	 * 이유가 없다. 여기에 이름을 추가하는 것은 <b>격리 규칙에 구멍을 내는 일</b>이므로
	 * 추가할 때는 왜 안전한지 근거가 있어야 한다.
	 */
	private static final Set<String> SCOPE_FREE_METHODS = Set.of("save");

	private static final List<Class<?>> REPOSITORIES = List.of(
			DataSourceRepository.class,
			FinancialAccountRepository.class,
			LoanAccountRepository.class,
			SyncJobRepository.class,
			AccountVerificationRepository.class,
			ExternalCredentialRepository.class);

	@Test
	@DisplayName("선언한 모든 조회·수정 메서드가 businessId 파라미터를 받는다")
	void everyQueryMethodIsBusinessScoped() {
		for (Class<?> repository : REPOSITORIES) {
			for (Method method : repository.getDeclaredMethods()) {
				if (SCOPE_FREE_METHODS.contains(method.getName())) {
					continue;
				}
				boolean scoped = Arrays.stream(method.getParameters())
						.map(Parameter::getName)
						.anyMatch(SCOPE_PARAMETER::equals);

				assertThat(scoped)
						.as("%s#%s 가 businessId 를 받지 않는다 — 이 메서드는 남의 사업장 데이터를 돌려줄 수 있다",
								repository.getSimpleName(), method.getName())
						.isTrue();
			}
		}
	}

	@Test
	@DisplayName("-parameters 가 켜져 있다 — 꺼지면 위 검사가 통째로 무력해진다")
	void parameterNamesAreRetained() {
		Method probe = Arrays.stream(DataSourceRepository.class.getDeclaredMethods())
				.filter(m -> m.getName().equals("findAllByBusinessIdOrderByCreatedAtAsc"))
				.findFirst()
				.orElseThrow();

		// -parameters 가 없으면 이름이 arg0 으로 나온다. 그러면 위 테스트는 전부
		// "businessId 없음" 으로 실패하는 게 아니라, 이름 비교가 항상 거짓이 되어
		// 실패한다 — 즉 조용히 통과하지는 않는다. 그래도 원인을 여기서 바로 알려준다.
		assertThat(probe.getParameters()[0].getName())
				.as("컴파일 옵션 -parameters 가 꺼졌다. 파라미터 이름 기반 격리 검사가 동작하지 않는다")
				.isEqualTo("businessId");
	}

	@Test
	@DisplayName("Repository 가 JpaRepository·CrudRepository 를 상속하지 않는다")
	void repositoriesDoNotInheritUnscopedMethods() {
		// 상속하면 findById·findAll·deleteAll 이 딸려 온다. 전부 businessId 없이 도는
		// 메서드이고, 위 리플렉션 검사는 '선언된' 메서드만 보므로 잡히지 않는다.
		// 자동완성에 뜨는 findById 를 한 번 쓰면 그 자리에서 격리가 뚫린다.
		for (Class<?> repository : REPOSITORIES) {
			assertThat(JpaRepository.class.isAssignableFrom(repository))
					.as("%s 가 JpaRepository 를 상속한다 — businessId 없는 메서드가 딸려 온다",
							repository.getSimpleName())
					.isFalse();
			assertThat(CrudRepository.class.isAssignableFrom(repository))
					.as("%s 가 CrudRepository 를 상속한다", repository.getSimpleName())
					.isFalse();
			assertThat(Repository.class.isAssignableFrom(repository))
					.as("%s 는 마커 Repository 를 상속해야 한다", repository.getSimpleName())
					.isTrue();
		}
	}

	@Test
	@DisplayName("이 패키지의 Repository 를 목록에서 빠뜨리지 않았다")
	void repositoryListIsComplete() {
		JavaClasses classes = new ClassFileImporter()
				.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages(PACKAGE);

		// 새 Repository 를 추가하고 위 목록에 넣는 것을 잊으면 검사에서 빠진다.
		// 그 누락 자체를 실패로 만든다.
		List<String> declared = classes.stream()
				.filter(c -> c.isInterface())
				.filter(c -> c.getSimpleName().endsWith("Repository"))
				.map(c -> c.getSimpleName())
				.sorted()
				.toList();

		List<String> covered = REPOSITORIES.stream()
				.map(Class::getSimpleName)
				.sorted()
				.toList();

		assertThat(declared)
				.as("REPOSITORIES 목록에 빠진 Repository 가 있다")
				.containsExactlyElementsOf(covered);
	}
}
