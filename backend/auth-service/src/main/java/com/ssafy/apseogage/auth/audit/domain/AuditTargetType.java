package com.ssafy.apseogage.auth.audit.domain;

/** 감사 기록이 가리키는 대상의 종류 (BE-040-2). 컬럼 길이가 50 이라 이 이름들은 그 안이어야 한다. */
public enum AuditTargetType {
	USER,
	AUTH_IDENTITY,
	BUSINESS,
}
