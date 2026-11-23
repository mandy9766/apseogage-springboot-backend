package com.ssafy.apseogage.simulation.optimization.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.ssafy.apseogage.simulation.card.domain.CardSnapshot;
import com.ssafy.apseogage.simulation.card.infrastructure.JdbcCardSnapshotRepository;
import com.ssafy.apseogage.simulation.engine.application.TwinSnapshotPort;
import com.ssafy.apseogage.simulation.engine.domain.OperatingPolicy;
import com.ssafy.apseogage.simulation.engine.infrastructure.RestTwinSnapshotClient;
import com.ssafy.apseogage.simulation.run.application.SimulationJobIntake;
import com.ssafy.apseogage.simulation.run.domain.JobStatus;
import com.ssafy.apseogage.simulation.scenario.infrastructure.JdbcScenarioVersionRepository;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OperatingProfileUserContextTest {
    private final JdbcScenarioVersionRepository versions = mock(JdbcScenarioVersionRepository.class);
    private final SimulationJobIntake intake = mock(SimulationJobIntake.class);

    private OperatingProfileService service(TwinSnapshotPort twins) {
        when(versions.current(77L, 42L, "scn_test", false))
                .thenReturn(new JdbcScenarioVersionRepository.Version(1, 17, 7, "DRAFT"));
        return new OperatingProfileService(versions, mock(DataSource.class), twins, intake);
    }

    private OperatingProfileService.Command command(boolean autoPlace) {
        var policy = new OperatingPolicy(OperatingPolicy.ProfileType.KEEP_RESERVE, new BigDecimal("0.1"),
                "BASELINE_REVENUE", "MONTH_END_CASH_BALANCE", "V6_20260908");
        return new OperatingProfileService.Command(77, 42, "scn_test", policy, autoPlace,
                7, 18, "key-user", "req-user", 953L);
    }

    private List<CardSnapshot> cards() {
        return List.of(CardSnapshot.builder().cardId("card_test").scheduleMode("AUTO_PLACED").locked(false).enabled(true)
                .allowedMonths(List.of(new CardSnapshot.AllowedMonth(YearMonth.of(2026, 10), null))).build());
    }

    /**
     * {@code autoPlace=true} 는 Twin 을 이 스레드에서 읽지 않는다 — 접수만 하고 202 를 돌려주므로
     * Financial 호출 자체가 없다. 그 경로의 actor 전달은
     * {@link #asynchronousOptimizationRetainsActorInAcceptedJobCommand} 가 접수 커맨드로 검증한다.
     * 여기서는 실제로 HTTP 를 타는 {@code autoPlace=false} 만 본다.
     */
    @Test
    void synchronousEvaluationCarriesActorToFinancialHttp() throws Exception {
        AtomicReference<String> user = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            user.set(exchange.getRequestHeaders().getFirst("X-User-Id"));
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try (var ignored = mockConstruction(JdbcCardSnapshotRepository.class,
                (repository, context) -> when(repository.findAll(17L)).thenReturn(cards()))) {
            var service = service(new RestTwinSnapshotClient("http://127.0.0.1:" + server.getAddress().getPort()));
            assertThatThrownBy(() -> service.evaluate(command(false)))
                    .isInstanceOf(TwinSnapshotPort.TwinNotFoundException.class);
            assertThat(user.get()).isEqualTo("953");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void asynchronousOptimizationRetainsActorInAcceptedJobCommand() {
        when(intake.accept(any())).thenReturn(new SimulationJobIntake.IntakeResult("job_opt", "OPTIMIZATION",
                JobStatus.QUEUED, 7L, 18, Instant.now(), false, null));
        try (var ignored = mockConstruction(JdbcCardSnapshotRepository.class,
                (repository, context) -> when(repository.findAll(17L)).thenReturn(cards()))) {
            var result = service(mock(TwinSnapshotPort.class)).evaluate(command(true));
            assertThat(result.accepted().jobId()).isEqualTo("job_opt");
            var accepted = ArgumentCaptor.forClass(SimulationJobIntake.IntakeCommand.class);
            verify(intake).accept(accepted.capture());
            assertThat(accepted.getValue().requestedByUserId()).isEqualTo(953L);
        }
    }
}
