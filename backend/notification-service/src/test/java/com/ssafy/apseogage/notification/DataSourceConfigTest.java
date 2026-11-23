package com.ssafy.apseogage.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * DataSource 배선 검증 (Phase 3-C).
 *
 * <p>Spring Context 가 뜨는 것만으로는 부족하다. 실제로 확인하는 것:
 * <ul>
 *   <li>Connection Pool 크기가 설계값(서비스당 8, 합계 32)인가 — 체크리스트 Phase 3
 *   <li>이 서비스가 자기 Schema 를 기본값으로 보는가 — CLAUDE.md 6 Data Ownership
 *   <li>세션 타임존이 KST 인가 — NFR-001 결정론의 전제
 *   <li>Hibernate 가 Schema 에 손대지 않는가 (ddl-auto=none) — Flyway 소유
 * </ul>
 *
 * <p>H2 가 아니라 운영과 같은 PostgreSQL 17 이미지를 쓴다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(PostgresTestSupport.class)
class DataSourceConfigTest {

	@Autowired
	private DataSource dataSource;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@Test
	@DisplayName("Connection Pool 은 서비스당 8개다 (4개 서비스 합계 32, max_connections=100 여유)")
	void connectionPoolIsSizedAsDesigned() {
		assertThat(dataSource).isInstanceOf(HikariDataSource.class);

		HikariDataSource hikari = (HikariDataSource) dataSource;
		assertThat(hikari.getMaximumPoolSize()).isEqualTo(8);
		assertThat(hikari.getMinimumIdle()).isEqualTo(2);
		assertThat(hikari.getPoolName()).isEqualTo("notification-service-pool");
	}

	@Test
	@DisplayName("운영과 같은 PostgreSQL 17 에 붙는다")
	void connectsToPostgres17() throws Exception {
		try (Connection c = dataSource.getConnection()) {
			assertThat(c.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
			assertThat(c.getMetaData().getDatabaseMajorVersion()).isEqualTo(17);
		}
	}

	@Test
	@DisplayName("Hibernate 기본 Schema 가 이 서비스 소유 Schema(notification) 로 고정돼 있다")
	void hibernateDefaultSchemaIsOwnSchema() {
		// 다른 서비스 Schema 의 테이블을 매핑하면 이 설정 때문에 즉시 깨진다.
		// CLAUDE.md 6 Data Ownership 을 설정 수준에서 강제하는 지점이다.
		assertThat(entityManagerFactory.getProperties().get("hibernate.default_schema"))
				.isEqualTo("notification");
	}

	@Test
	@DisplayName("DB 세션 타임존은 Asia/Seoul 이다 (NFR-001 결정론의 전제)")
	void sessionTimeZoneIsSeoul() throws Exception {
		try (Connection c = dataSource.getConnection();
				Statement st = c.createStatement();
				ResultSet rs = st.executeQuery("SHOW timezone")) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getString(1)).isEqualTo("Asia/Seoul");
		}
	}

	@Test
	@DisplayName("Hibernate 가 Schema 를 만들지 않는다 — 소유자는 Flyway 다")
	void hibernateDoesNotOwnSchema() {
		// create / create-drop / update 가 되면 Hibernate 가 엔티티를 보고 테이블을 만들거나
		// 고친다. 그러면 Flyway Migration 과 실제 스키마가 조용히 어긋나고,
		// 로컬에서는 되는데 운영에서 안 되는 상황이 된다.
		//
		// validate 는 허용한다. 스키마를 바꾸지 않고 대조만 하므로 소유자는 여전히 Flyway 다.
		// 오히려 엔티티와 스키마가 어긋난 채로 기동되는 것을 막아준다 —
		// 롤백으로 스키마가 앞선 상태를 Health 가 감지하지 못하는 문제의 대응이다.
		assertThat(entityManagerFactory.getProperties().get("hibernate.hbm2ddl.auto"))
				.isIn(null, "none", "validate");
	}
}
