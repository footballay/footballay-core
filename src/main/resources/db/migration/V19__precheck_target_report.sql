-- 판정 리포트(provider별 G1·G2·G3·공통 이슈)를 target에 JSON 하나로 저장한다.
-- 경기 종료와 POST 체크포인트마다 S3 원문으로 다시 계산해 덮어쓴다. 경기당 수십 KB 수준이다.
ALTER TABLE fixture_precheck_target ADD COLUMN report JSONB;
ALTER TABLE fixture_precheck_target ADD COLUMN report_computed_at TIMESTAMP WITH TIME ZONE;
