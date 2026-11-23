package com.ssafy.apseogage.financial.integration.domain;

/**
 * 시연 사업장이 화면에서 불러오는 가져오기 원본 (FR-DATA-021).
 *
 * <p>운영자 스크립트가 올리던 것과 <b>같은 바이트</b>다. 그래야 파일 해시·중복 판정이 같다.
 * 정산 JSON 은 호출할 때 다시 읽어 manifest 의 sha256 과 대조한 값이다.
 */
public record DemoSeedImportSources(String datasetVersion, String manifestHash, byte[] posCsv, byte[] settlementsJson) {
}
