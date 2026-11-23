package com.ssafy.apseogage.auth.business.application;

/**
 * BIZ-01 결과.
 *
 * @param business 만들어졌거나 이미 있던 사업장
 * @param created 이번 요청이 만들었으면 {@code true}({@code 201}),
 *     같은 {@code Idempotency-Key} 의 재요청이면 {@code false}({@code 200})
 */
public record BusinessCreation(BusinessView business, boolean created) {
}
