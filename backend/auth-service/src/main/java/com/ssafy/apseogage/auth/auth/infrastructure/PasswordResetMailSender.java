package com.ssafy.apseogage.auth.auth.infrastructure;

import com.ssafy.apseogage.auth.auth.application.PasswordResetIssued;
import com.ssafy.apseogage.auth.auth.domain.EmailAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 비밀번호 재설정 링크 발송 (AUTH-13 · S15P21A308-452).
 *
 * <p>{@code @Async} 다 — 호출자(Controller)의 응답시간에 발송 소요를 얹으면 "계정이 있어서
 * 메일을 보내느라 걸린 시간"과 "계정이 없어 바로 끝난 시간"이 갈려 AUTH-13 §2 가 막으려는
 * 계정 열거 통로가 응답시간 쪽으로 다시 열린다.
 */
@Component
public class PasswordResetMailSender {

	private static final Logger log = LoggerFactory.getLogger(PasswordResetMailSender.class);

	private final JavaMailSender mailSender;
	private final String fromAddress;
	private final String linkBaseUrl;

	public PasswordResetMailSender(
			JavaMailSender mailSender,
			@Value("${apseogage.auth.password-reset.mail-from}") String fromAddress,
			@Value("${apseogage.auth.password-reset.link-base-url}") String linkBaseUrl) {
		this.mailSender = mailSender;
		this.fromAddress = fromAddress;
		this.linkBaseUrl = linkBaseUrl;
	}

	@Async
	public void send(PasswordResetIssued issued) {
		String token = URLEncoder.encode(issued.rawToken(), StandardCharsets.UTF_8);
		String link = linkBaseUrl + "/?token=" + token + "#reset-new";

		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(fromAddress);
		message.setTo(issued.email());
		message.setSubject("[앞서가게] 비밀번호 재설정");
		message.setText(
				"비밀번호 재설정을 요청하셨네요.\n\n"
						+ "아래 링크를 30분 안에 눌러 새 비밀번호를 정해주세요.\n"
						+ link + "\n\n"
						+ "요청한 적이 없다면 이 메일을 무시하셔도 됩니다.");

		try {
			mailSender.send(message);
		} catch (RuntimeException e) {
			// 발송 실패를 호출자에게 전파하지 않는다 — AUTH-13 §2 응답은 이미 나갔다.
			// 토큰 원문·이메일 원문은 로그에 남기지 않는다 (NFR-008).
			log.warn("비밀번호 재설정 메일 발송 실패 (to={})", EmailAddress.mask(issued.email()), e);
		}
	}
}
