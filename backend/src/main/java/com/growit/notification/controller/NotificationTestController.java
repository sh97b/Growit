package com.growit.notification.controller;

import com.growit.auth.security.CurrentUserProvider;
import com.growit.notification.dto.PushTestResponse;
import com.growit.notification.service.PushSubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "알림", description = "알림 진단")
@RestController
@RequestMapping("/api/notifications/test")
public class NotificationTestController {

	private final PushSubscriptionService pushSubscriptionService;
	private final CurrentUserProvider currentUserProvider;

	public NotificationTestController(PushSubscriptionService pushSubscriptionService,
			CurrentUserProvider currentUserProvider) {
		this.pushSubscriptionService = pushSubscriptionService;
		this.currentUserProvider = currentUserProvider;
	}

	@Operation(summary = "내 구독 전체로 테스트 알림 1건을 즉시 보내고 결과를 돌려줌 (하루 5회, 초과하면 429 PUSH_LIMIT_EXCEEDED)")
	@PostMapping
	public PushTestResponse test() {
		return pushSubscriptionService.sendTestDetailed(currentUserProvider.getCurrentUserId());
	}
}
