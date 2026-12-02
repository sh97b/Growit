package com.growit.record.service;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 이전 기록 한 건. improvement(나아진 점)는 두 칸으로 쓴 기록에만 값이 있고, 없으면 JSON에서 뺀다. */
record AnalysisHistoryItem(Long id, String date, String content, String difficulty,
		@JsonInclude(JsonInclude.Include.NON_NULL) String improvement) {

	AnalysisHistoryItem(Long id, String date, String content, String difficulty) {
		this(id, date, content, difficulty, null);
	}
}
