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

	/** 어려움을 넘기거나 해낸 기록(AI 분석의 성취형 판정과 같다). */
	public static boolean isAchievement(ActivityRecord record) {
		return RecordAnalysisService.isAchievement(record.getContent(), record.getDifficulty(),
				feelingDirection(record));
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
