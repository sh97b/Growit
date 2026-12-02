package com.growit.record.service;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * feelingDirection(GOOD·NEUTRAL·HARD)은 힘든 날에는 위로를 먼저 건네도록 알려 주는 값이다. id는 AI가 "이 기록"을 nextAction의 근거로
 * 가리킬 수 있게 넘긴다(history의 기록과 같은 방식). achievement는 서버가 계산한 성취형 여부(나아진 점을 적었거나 어려움을 넘기거나
 * 해낸 기록)로, true이면 AI가 구체적 사실을 짚은 뒤 직접 인정을 한 번 건넨다.
 *
 * <p>메모는 기록의 두 칸 여부(notesSplit)에 따라 다르게 넘긴다. 두 칸 기록은 difficulty(막힌 점)와 improvement(나아진 점)를
 * 따로, 옛 한 칸 기록은 note 하나로 넘긴다. 값이 없는 키는 JSON에서 뺀다.
 */
record AnalysisRecordInput(String date, String content, @JsonInclude(JsonInclude.Include.NON_NULL) String difficulty,
		String feeling, Integer minutes, Long id, String feelingDirection, boolean achievement,
		@JsonInclude(JsonInclude.Include.NON_NULL) String improvement,
		@JsonInclude(JsonInclude.Include.NON_NULL) String note) {

	AnalysisRecordInput(String date, String content, String difficulty, String feeling, Integer minutes, Long id,
			String feelingDirection, boolean achievement) {
		this(date, content, difficulty, feeling, minutes, id, feelingDirection, achievement, null, null);
	}

	AnalysisRecordInput(String date, String content, String difficulty, String feeling, Integer minutes, Long id,
			String feelingDirection) {
		this(date, content, difficulty, feeling, minutes, id, feelingDirection, false, null, null);
	}

	AnalysisRecordInput(String date, String content, String difficulty, String feeling, Integer minutes) {
		this(date, content, difficulty, feeling, minutes, null, null, false, null, null);
	}

	/** 막힌 점(두 칸 기록) 또는 옛 한 칸 메모. 위로형·부가 작업 검사처럼 "남은 어려움"을 보는 곳에서 쓴다. */
	@JsonIgnore
	String hardText() {
		if (difficulty != null && !difficulty.isBlank()) {
			return difficulty;
		}
		return note == null ? "" : note;
	}

	/** 사용자가 이번 기록에 적은 메모 전체(막힌 점·나아진 점·옛 메모). 근거 없는 낱말 검사의 자료다. */
	@JsonIgnore
	String allNotesText() {
		return (difficulty == null ? "" : difficulty) + " " + (improvement == null ? "" : improvement) + " "
				+ (note == null ? "" : note);
	}
}
