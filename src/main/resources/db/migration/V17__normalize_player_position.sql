-- #71 선수 포지션 표기를 한 글자(G/D/M/F)로 통일
-- 규칙은 ApiSportsPlayerPositionPolicy와 같다: 앞뒤 공백(스페이스·탭·개행) 제거 후 대소문자 무시 비교.
-- 알려진 값(Goalkeeper/Defender/Midfielder/Attacker, G/D/M/F)만 바꾸고,
-- 그 외 값과 NULL은 건드리지 않는다. 이미 정규화된 행은 갱신하지 않는다.

UPDATE player_apisports
SET position = CASE UPPER(BTRIM(position, E' \t\r\n'))
    WHEN 'GOALKEEPER' THEN 'G'
    WHEN 'DEFENDER' THEN 'D'
    WHEN 'MIDFIELDER' THEN 'M'
    WHEN 'ATTACKER' THEN 'F'
    ELSE UPPER(BTRIM(position, E' \t\r\n'))
END
WHERE UPPER(BTRIM(position, E' \t\r\n')) IN ('GOALKEEPER', 'DEFENDER', 'MIDFIELDER', 'ATTACKER', 'G', 'D', 'M', 'F')
  AND position NOT IN ('G', 'D', 'M', 'F');

UPDATE player_core
SET position = CASE UPPER(BTRIM(position, E' \t\r\n'))
    WHEN 'GOALKEEPER' THEN 'G'
    WHEN 'DEFENDER' THEN 'D'
    WHEN 'MIDFIELDER' THEN 'M'
    WHEN 'ATTACKER' THEN 'F'
    ELSE UPPER(BTRIM(position, E' \t\r\n'))
END
WHERE UPPER(BTRIM(position, E' \t\r\n')) IN ('GOALKEEPER', 'DEFENDER', 'MIDFIELDER', 'ATTACKER', 'G', 'D', 'M', 'F')
  AND position NOT IN ('G', 'D', 'M', 'F');
