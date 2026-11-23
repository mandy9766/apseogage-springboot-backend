package com.ssafy.apseogage.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/** {@code @EnableAsync} — 재설정 메일 발송(S15P21A308-452)이 계정 존재 여부에 따른 응답시간 차이(AUTH-13 §2)를 만들지 않도록 비동기로 보낸다. */
@EnableAsync
@SpringBootApplication
public class AuthApplication {

	public static void main(String[] args) {
		SpringApplication.run(AuthApplication.class, args);
	}
}
