-- 기록의 "막힌 점"(difficulty)과 "나아진 점"(improvement)을 두 칸으로 나눈다.
-- 기존 difficulty 칸은 그대로 "막힌 점"이고, notes_split=FALSE인 행은 예전 한 칸 메모("막힌 점이나 나아진 점")를 뜻한다.
ALTER TABLE records ADD COLUMN improvement TEXT NULL;
ALTER TABLE records ADD COLUMN notes_split BOOLEAN NOT NULL DEFAULT FALSE;
