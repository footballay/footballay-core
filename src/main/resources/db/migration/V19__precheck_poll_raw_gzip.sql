-- raw 저장소(S3)가 꺼진 환경에서도 관측 원문을 잃지 않도록 poll 행에 gzip 원문을 둔다.
-- 경기당 약 520행, gzip 기준 약 10MB 수준이다.
ALTER TABLE fixture_precheck_poll ADD COLUMN raw_gzip BYTEA;
