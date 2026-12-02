package com.growit.notification.dto;

/**
 * 테스트 알림 결과. status는 NO_SUBSCRIPTION(구독 없음)·NOT_CONFIGURED(서버 VAPID 키 없음)·SENT(전부 성공)·
 * PARTIAL(일부 실패)·FAILED(전부 실패). removed는 만료·깨져서 정리한 기기 수다.
 */
public record PushTestResponse(String status, int sent, int failed, int removed) {
}
