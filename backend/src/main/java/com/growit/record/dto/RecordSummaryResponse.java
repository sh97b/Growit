package com.growit.record.dto;

import com.growit.record.entity.AiStatus;
import com.growit.record.entity.Feeling;
import java.time.LocalDate;
import java.util.List;

public record RecordSummaryResponse(
		Long id,
		Long hobbyId,
		LocalDate recordDate,
		String content,
		Integer minutes,
		String difficulty,
		Feeling feeling,
		boolean isMilestone,
		AiStatus aiStatus,
		RecordAnalysisSummary analysis,
		String feelingLabel,
		String feelingDirection,
		/** 유효 태그와 출처(USER·AI·null). AI 분석이 없는 기록도 직접 단 태그가 있으면 채워진다. */
		List<String> tags,
		String tagsSource,
		String improvement,
		boolean notesSplit) {

	public RecordSummaryResponse(Long id, Long hobbyId, LocalDate recordDate, String content, Integer minutes,
			String difficulty, Feeling feeling, boolean isMilestone, AiStatus aiStatus, RecordAnalysisSummary analysis,
			String feelingLabel, String feelingDirection) {
		this(id, hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, aiStatus, analysis,
				feelingLabel, feelingDirection, List.of(), null, null, false);
	}

	public RecordSummaryResponse(Long id, Long hobbyId, LocalDate recordDate, String content, Integer minutes,
			String difficulty, Feeling feeling, boolean isMilestone, AiStatus aiStatus, RecordAnalysisSummary analysis) {
		this(id, hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, aiStatus, analysis, null,
				null, List.of(), null, null, false);
	}
}
