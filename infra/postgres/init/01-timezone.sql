-- 전 구간 KST 고정 (docs 3-1).
-- 컬럼은 TIMESTAMPTZ 를 쓰고, 세션 기본 타임존을 Asia/Seoul 로 맞춘다.
-- FR-SIM-004 일 단위 잔액 계산의 하루 경계가 어긋나지 않게 하기 위함이다.
ALTER DATABASE apseogage SET timezone TO 'Asia/Seoul';
