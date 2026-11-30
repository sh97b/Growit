-- 사용자가 직접 편집한 태그(JSON 문자열 배열). NULL이면 편집한 적이 없어 AI 태그를 쓴다. 빈 배열은 "태그 없음"으로 고른 것.
-- ai_analysis는 분석을 다시 돌리거나 건너뛸 때 비워지므로 별도 칸에 두어야 사용자가 고친 태그가 남는다.
ALTER TABLE records ADD COLUMN user_tags JSON NULL;
