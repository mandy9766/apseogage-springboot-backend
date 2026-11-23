package com.ssafy.apseogage.financial.transaction.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.Repository;

/**
 * {@code transaction/} 의 Repository 도 같은 격리 규칙을 지킨다.
 *
 * <p>BE-003 이 {@code datasource.infrastructure} 에 만든 규칙과 같다. 규칙을 문서로만 두면
 * 패키지가 늘어날 때마다 새 구멍이 난다 — 그래서 패키지마다 같은 검사를 건다.
 *
 * <p>여기에는 격리 면제 메서드가 없다. {@code save} 조차 쓰지 않는다 — 적재는
 * {@code ON CONFLICT DO NOTHING} 인 명시 INSERT 이고 {@code businessId} 를 직접 받는다.
 */
class TransactionRepositoryIsolationRulesTest {

	private static final String PACKAGE = "com.ssafy.apseogage.financial.transaction.infrastructure";

	private static final String SCOPE_PARAMETER = "businessId";

	private static final List<Class<?>> REPOSITORIES = List.of(
			CashFlowEventRepository.class,
			SourceRecordStatusRepository.class);

	@Test
	@DisplayName("선언한 모든 조회·수정 메서드가 businessId 파라미터를 받는다")
	void everyQueryMethodIsBusinessScoped() {
		for (Class<?> repository : REPOSITORIES) {
			for (Method method : repository.getDeclaredMethods()) {
				boolean scoped = Arrays.stream(method.getParameters())
						.map(Parameter::getName)
						.anyMatch(SCOPE_PARAMETER::equals);

				assertThat(scoped)
						.as("%s#%s 가 businessId 를 받지 않는다 — 남의 사업장 데이터를 건드릴 수 있다",
								repository.getSimpleName(), method.getName())
						.isTrue();
			}
		}
	}

	@Test
	@DisplayName("Repository 가 JpaRepository·CrudRepository 를 상속하지 않는다")
	void repositoriesDoNotInheritUnscopedMethods() {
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

		List<String> declared = classes.stream()
				.filter(c -> c.isInterface())
				.filter(c -> c.getSimpleName().endsWith("Repository"))
				.map(c -> c.getSimpleName())
				.sorted()
				.toList();

		assertThat(declared)
				.as("REPOSITORIES 목록에 빠진 Repository 가 있다")
				.containsExactlyElementsOf(REPOSITORIES.stream().map(Class::getSimpleName).sorted().toList());
	}
}
