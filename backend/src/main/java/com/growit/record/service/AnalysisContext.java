package com.growit.record.service;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 서버가 계산한 맥락. daysSincePreviousRecord는 첫 기록이면 null이다(AI는 이 값을 세지 않고 그대로 읽는다).
 * previousHobbyRecordCount는 이 분야의 이전 기록 수(최대 5)로, 첫 기록·초반 여부를 AI가 읽는 값이다.
 */
record AnalysisContext(boolean isFirstRecord, Integer daysSincePreviousRecord,
		@JsonInclude(JsonInclude.Include.NON_NULL) Integer previousHobbyRecordCount) {

	AnalysisContext(boolean isFirstRecord, Integer daysSincePreviousRecord) {
		this(isFirstRecord, daysSincePreviousRecord, null);
	}
}
