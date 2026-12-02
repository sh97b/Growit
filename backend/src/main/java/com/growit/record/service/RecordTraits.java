package com.growit.record.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.growit.record.entity.ActivityRecord;

/** 기록 한 건의 파생 특성. 성장 집계가 AI 분석과 같은 판정(성취형·해 본 제안)을 쓰도록 한 곳에 둔다. */
public final class RecordTraits {

	private RecordTraits() {
	}

	public static String feelingDirection(ActivityRecord record) {
		if (record.getFeeling() == null) {
			return record.getFeelingDirection();
		}
		return switch (record.getFeeling()) {
			case PROUD, RELIEVED -> "GOOD";
			case NEUTRAL -> "NEUTRAL";
			case STUCK -> "HARD";
		};
	}

	/** 나아진 점(두 칸 기록만). 비었거나 옛 한 칸 기록이면 null. */
	public static String improvementOf(ActivityRecord record) {
		String value = record.isNotesSplit() ? record.getImprovement() : null;
		return value == null || value.isBlank() ? null : value;
	}

	/** 막힌 점을 한 칸 메모(note)로 넘겨야 하는 옛 기록인지. */
	public static boolean isLegacyNote(ActivityRecord record) {
		return !record.isNotesSplit();
	}

	/** 나아진 점을 적었거나 어려움을 넘기거나 해낸 기록(AI 분석의 성취형 판정과 같다). */
	public static boolean isAchievement(ActivityRecord record) {
		return RecordAnalysisService.isAchievement(record.getContent(), improvementOf(record),
				isLegacyNote(record) ? record.getDifficulty() : null, feelingDirection(record));
	}

	/** 사용자가 '다음에 해 볼 일'을 해 봤다고 표시한 기록인지. 상태는 ai_analysis JSON 안에만 있다. */
	public static boolean isNextActionTried(ActivityRecord record, ObjectMapper objectMapper) {
		if (record.getAiAnalysis() == null) {
			return false;
		}
		try {
			return "TRIED".equals(objectMapper.readTree(record.getAiAnalysis()).path("nextAction").path("state").asText(null));
		} catch (Exception e) {
			return false;
		}
	}
}
