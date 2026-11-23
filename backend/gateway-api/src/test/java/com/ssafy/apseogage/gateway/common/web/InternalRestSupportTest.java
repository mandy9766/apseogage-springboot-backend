package com.ssafy.apseogage.gateway.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.apseogage.gateway.common.error.BusinessException;
import com.ssafy.apseogage.gateway.common.error.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 도메인 클라이언트들이 공유하는 4xx 매핑의 성질을 고정한다 (결정 ③).
 *
 * <p>REC 의 12건은 REC 경로 전체를 지키는 역할이 따로 있어 여기로 옮기지 않았다. 이 테스트는
 * 헬퍼 자체 — 화이트리스트 밖·상태 불일치·본문 손상이 전부 {@code 503} 으로 닫히고,
 * {@code VALIDATION_ERROR} 만 정제된 내용을 싣는다는 것 — 만 본다.
 */
class InternalRestSupportTest {

	private static final ObjectMapper MAPPER = JsonMapper.builder().build();
	private static final Set<ErrorCode> PUBLIC = EnumSet.of(ErrorCode.VALIDATION_ERROR, ErrorCode.CARD_LOCKED);

	@Test
	@DisplayName("화이트리스트 밖 코드는 503 이다 — 내부 배선 오류(401)가 공개 401 로 새지 않는다")
	void codeOutsideWhitelistBecomesUnavailable() {
		var e = mapped(HttpStatus.UNAUTHORIZED, "{\"code\":\"UNAUTHORIZED\",\"message\":\"내부 헤더 누락\"}");
		assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
		assertThat(e.details()).isEmpty();
	}

	@Test
	@DisplayName("코드는 화이트리스트 안인데 HTTP 상태가 그 코드의 상태와 다르면 503 이다")
	void statusMismatchBecomesUnavailable() {
		// CARD_LOCKED 는 422 인데 400 으로 왔다 — 누가 코드를 잘못 붙인 것이다. 믿지 않는다.
		var e = mapped(HttpStatus.BAD_REQUEST, "{\"code\":\"CARD_LOCKED\"}");
		assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	@Test
	@DisplayName("VALIDATION_ERROR 만 메시지와 details 를 싣고, 그 외 공개 코드는 표준 문구만이다")
	void onlyValidationErrorCarriesMessageAndDetails() {
		var validation = mapped(HttpStatus.BAD_REQUEST,
				"{\"code\":\"VALIDATION_ERROR\",\"message\":\"실행 월 형식\",\"details\":[{\"field\":\"executionMonths\",\"reason\":\"YYYY-MM\"}]}");
		assertThat(validation.errorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
		assertThat(validation.getMessage()).isEqualTo("실행 월 형식");
		assertThat(validation.details()).hasSize(1);
		assertThat(validation.details().get(0).field()).isEqualTo("executionMonths");
		assertThat(validation.details().get(0).reason()).isEqualTo("YYYY-MM");

		var locked = mapped(HttpStatus.UNPROCESSABLE_ENTITY,
				"{\"code\":\"CARD_LOCKED\",\"message\":\"내부 문구는 밖으로 나가지 않는다\",\"details\":[{\"field\":\"x\",\"reason\":\"y\"}]}");
		assertThat(locked.errorCode()).isEqualTo(ErrorCode.CARD_LOCKED);
		assertThat(locked.getMessage()).isEqualTo(ErrorCode.CARD_LOCKED.message());
		assertThat(locked.details()).isEmpty();
	}

	@Test
	@DisplayName("메시지 240자 초과는 표준 문구로 대체하고, details 는 20건·field 80자·reason 240자에서 끊는다")
	void limitsAreEnforced() {
		String longMessage = "가".repeat(InternalRestSupport.MAX_PUBLIC_MESSAGE_LENGTH + 1);
		var details = new StringBuilder("[");
		for (int i = 0; i < 25; i++) {
			if (i > 0) details.append(',');
			details.append("{\"field\":\"f").append(i).append("\",\"reason\":\"r\"}");
		}
		details.append(",{\"field\":\"").append("f".repeat(81)).append("\",\"reason\":\"r\"}");
		details.append(",{\"field\":\"ok\",\"reason\":\"").append("r".repeat(241)).append("\"}]");

		var e = mapped(HttpStatus.BAD_REQUEST,
				"{\"code\":\"VALIDATION_ERROR\",\"message\":\"" + longMessage + "\",\"details\":" + details + "}");

		assertThat(e.getMessage()).isEqualTo(ErrorCode.VALIDATION_ERROR.message());
		assertThat(e.details()).hasSize(InternalRestSupport.MAX_PUBLIC_DETAILS);
		assertThat(e.details().get(19).field()).isEqualTo("f19");
	}

	@Test
	@DisplayName("details[].value 는 어떤 경우에도 응답에 실리지 않는다")
	void valueIsNeverForwarded() {
		var e = mapped(HttpStatus.BAD_REQUEST,
				"{\"code\":\"VALIDATION_ERROR\",\"details\":[{\"field\":\"amount\",\"reason\":\"음수\",\"value\":-1000}]}");
		assertThat(e.details()).hasSize(1);
		assertThat(e.details().get(0).value()).isNull();
	}

	@Test
	@DisplayName("빈 field 또는 빈 reason 항목, 객체가 아닌 항목은 폐기한다")
	void blankOrMalformedDetailsAreDropped() {
		var e = mapped(HttpStatus.BAD_REQUEST,
				"{\"code\":\"VALIDATION_ERROR\",\"details\":[{\"field\":\"\",\"reason\":\"r\"},{\"field\":\"f\",\"reason\":\" \"},\"문자열\",{\"field\":\"keep\",\"reason\":\"ok\"}]}");
		assertThat(e.details()).hasSize(1);
		assertThat(e.details().get(0).field()).isEqualTo("keep");
	}

	@Test
	@DisplayName("본문이 JSON 이 아니거나 code 가 없는 4xx 는 503 이다 — 원문을 되돌려 주지 않는다")
	void malformedBodyIsClosedAsUnavailable() {
		assertThat(mapped(HttpStatus.BAD_REQUEST, "<html>nginx</html>").errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
		assertThat(mapped(HttpStatus.BAD_REQUEST, "{\"message\":\"code 없음\"}").errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
		assertThat(mapped(HttpStatus.BAD_REQUEST, "{\"code\":\"NOT_AN_ENUM\"}").errorCode())
				.isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
	}

	private static BusinessException mapped(HttpStatus status, String body) {
		var e = HttpClientErrorException.create(status, status.getReasonPhrase(), new HttpHeaders(),
				body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
		return InternalRestSupport.mapped(e, MAPPER, PUBLIC);
	}
}
