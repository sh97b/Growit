package com.growit.record.dto;

import com.growit.record.entity.AiStatus;
import com.growit.record.entity.Feeling;
import java.time.LocalDate;
import java.util.List;

public record RecordResponse(
		Long id,
		Long hobbyId,
		LocalDate recordDate,
		String content,
		Integer minutes,
		String difficulty,
		Feeling feeling,
		boolean isMilestone,
		AiStatus aiStatus,
		RecordAnalysisResponse analysis,
		RecordNeighbor previousRecord,
		RecordNeighbor nextRecord,
		String feelingLabel,
		String feelingDirection,
		/** 분석이 FAILED일 때만, 하루 한도로 건너뛴 경우 "LIMIT". 그 밖에는 null. */
		String aiFailReason,
		/** 유효 태그(직접 편집했으면 그것, 아니면 AI 태그)와 출처(USER·AI·null). */
		List<String> tags,
		String tagsSource,
		/** 나아진 점(두 칸 모드 기록만 값이 있다). */
		String improvement,
		/** true면 difficulty=막힌 점·improvement=나아진 점, false(옛 기록)면 difficulty가 예전 한 칸 메모. */
		boolean notesSplit) {

	public RecordResponse(Long id, Long hobbyId, LocalDate recordDate, String content, Integer minutes,
			String difficulty, Feeling feeling, boolean isMilestone, AiStatus aiStatus,
			RecordAnalysisResponse analysis, RecordNeighbor previousRecord, RecordNeighbor nextRecord,
			String feelingLabel, String feelingDirection, String aiFailReason) {
		this(id, hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, aiStatus, analysis,
				previousRecord, nextRecord, feelingLabel, feelingDirection, aiFailReason, List.of(), null, null, false);
	}

	public RecordResponse withTags(List<String> newTags, String newSource) {
		return new RecordResponse(id, hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, aiStatus,
				analysis, previousRecord, nextRecord, feelingLabel, feelingDirection, aiFailReason, newTags, newSource,
				improvement, notesSplit);
	}

	public RecordResponse withNotes(String newImprovement, boolean newNotesSplit) {
		return new RecordResponse(id, hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, aiStatus,
				analysis, previousRecord, nextRecord, feelingLabel, feelingDirection, aiFailReason, tags, tagsSource,
				newImprovement, newNotesSplit);
	}

	public RecordResponse(Long id, Long hobbyId, LocalDate recordDate, String content, Integer minutes,
			String difficulty, Feeling feeling, boolean isMilestone, AiStatus aiStatus,
			RecordAnalysisResponse analysis, RecordNeighbor previousRecord, RecordNeighbor nextRecord,
			String feelingLabel, String feelingDirection) {
		this(id, hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, aiStatus, analysis,
				previousRecord, nextRecord, feelingLabel, feelingDirection, null);
	}

	public RecordResponse(Long id, Long hobbyId, LocalDate recordDate, String content, Integer minutes,
			String difficulty, Feeling feeling, boolean isMilestone, AiStatus aiStatus,
			RecordAnalysisResponse analysis, RecordNeighbor previousRecord, RecordNeighbor nextRecord) {
		this(id, hobbyId, recordDate, content, minutes, difficulty, feeling, isMilestone, aiStatus, analysis,
				previousRecord, nextRecord, null, null, null);
	}
}
