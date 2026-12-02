package com.growit.ai.service;

import com.fasterxml.jackson.annotation.JsonInclude;

/** difficulty는 막힌 점(옛 기록은 한 칸 메모)이고, improvement(나아진 점)는 두 칸으로 쓴 기록에만 따로 넘긴다. */
record ComparePayloadRecord(Long id, String recordDate, String content, String difficulty,
		@JsonInclude(JsonInclude.Include.NON_NULL) String improvement) {

	ComparePayloadRecord(Long id, String recordDate, String content, String difficulty) {
		this(id, recordDate, content, difficulty, null);
	}
}
