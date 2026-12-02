package com.growit.record.dto;

/** text(이전 기록과의 비교)와 support(잘한 점·응원)는 둘 중 하나가 null일 수 있다. cardKind는 COMPARE·STRENGTH·COMFORT이고 카드가 없으면(NONE) change 자체가 null이다. */
public record RecordAnalysisChange(String text, String support, RecordRelatedRecord evidence, String cardKind) {
}
