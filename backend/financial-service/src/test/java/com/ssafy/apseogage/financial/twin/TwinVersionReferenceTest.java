package com.ssafy.apseogage.financial.twin;
import static org.assertj.core.api.Assertions.*;
import com.ssafy.apseogage.financial.twin.infrastructure.TwinVersionReferenceReader;
import com.ssafy.apseogage.financial.common.web.InternalContext;
import com.ssafy.apseogage.financial.twin.presentation.TwinVersionReferenceController;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
@Testcontainers
class TwinVersionReferenceTest {
    @Container static final PostgreSQLContainer<?> DB=new PostgreSQLContainer<>("postgres:17.11");
    static TwinVersionReferenceController controller;
    @BeforeAll static void setup(){
        var ds=new DriverManagerDataSource(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword());var jdbc=new JdbcTemplate(ds);
        jdbc.execute("CREATE SCHEMA financial");
        jdbc.execute("CREATE TABLE financial.financial_twin(financial_twin_id bigint primary key,business_id bigint,store_id bigint)");
        jdbc.execute("CREATE TABLE financial.financial_twin_version(twin_version_id bigint primary key,financial_twin_id bigint,version_no bigint)");
        jdbc.execute("INSERT INTO financial.financial_twin VALUES(1,77,42),(2,78,42),(3,77,43),(4,77,NULL)");
        jdbc.execute("INSERT INTO financial.financial_twin_version VALUES(88,1,14),(89,2,14),(90,3,14),(91,4,14)");
        controller=new TwinVersionReferenceController(new TwinVersionReferenceReader(JdbcClient.create(ds)));
    }
    @Test void returnsOnlyScopeAndVersionReference(){
        var result=controller.reference(88,new InternalContext(7,77,42L,"simulation-service"));
        assertThat(result.twinVersionId()).isEqualTo(88);assertThat(result.versionNo()).isEqualTo(14);
    }
    @Test void foreignBusinessStoreSharedAndMissingNeverRevealReference(){
        for(long id:new long[]{89,90,91,999})assertThatThrownBy(()->controller.reference(id,new InternalContext(7,77,42L,"simulation-service")))
            .isInstanceOf(com.ssafy.apseogage.financial.common.error.BusinessException.class);
    }
}
