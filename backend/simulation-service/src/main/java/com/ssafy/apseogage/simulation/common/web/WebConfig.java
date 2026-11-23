package com.ssafy.apseogage.simulation.common.web;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * MVC 확장 등록.
 *
 * <p>{@code @EnableWebMvc} 를 쓰지 않는다 — Boot 의 자동 설정을 끄면 Jackson·오류 처리·
 * 정적 자원 설정을 전부 손으로 다시 맞춰야 한다.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

	private final InternalContextResolver internalContextResolver;

	public WebConfig(InternalContextResolver internalContextResolver) {
		this.internalContextResolver = internalContextResolver;
	}

	@Override
	public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
		resolvers.add(internalContextResolver);
	}
}
