package com.growit.record.dto;

/** 기록 목록 행의 "다음에 해 볼 일" 칩용: 제안 문장과 상태(null=아직, TRIED, HOLD). */
public record RecordNextActionBrief(String text, String state) {
}
