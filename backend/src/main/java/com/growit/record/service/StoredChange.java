package com.growit.record.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * text는 이전 기록과 같은 기준으로 비교한 변화, support는 잘한 점·응원·위로 문장이다. cardKind(COMPARE·STRENGTH·COMFORT)는 서버가 정한 카드 종류다(NONE은 change 자체를 저장하지 않는다). 예전 결과에는 support가 없고, 새 결과에서는 한쪽만
 * 검증을 통과하면 다른 쪽은 null이다(둘 다 null이면 change 자체를 저장하지 않는다).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.ALWAYS)
record StoredChange(String text, Long evidenceRecordId, String support, String cardKind) {

	/** 예전 저장값처럼 cardKind 없이 만드는 곳용(읽을 때는 resolvedCardKind로 해석한다). */
	StoredChange(String text, Long evidenceRecordId, String support) {
		this(text, evidenceRecordId, support, null);
	}

	/** cardKind가 없는 예전 결과: 달라진 점(text)이 있으면 COMPARE, 없으면 COMFORT(예전 응원 한마디 모양). */
	String resolvedCardKind() {
		if (cardKind != null) {
			return cardKind;
		}
		return text != null ? "COMPARE" : "COMFORT";
	}
}
