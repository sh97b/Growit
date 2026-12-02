package com.growit.notification.service;

import com.growit.notification.config.WebPushProperties;
import com.growit.notification.entity.PushSubscription;
import java.util.List;
import java.util.function.Consumer;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.Subscription;
import org.apache.http.HttpResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * 실제 전송은 nl.martijndwars.webpush에 맡긴다. VAPID 키가 비어 있으면(WebPushProperties.isEnabled()
 * false) 아무 것도 보내지 않고 DISABLED를 돌려준다 — 서버는 그래도 정상 시작한다.
 */
@Service
public class PushSenderService {

	private static final Logger log = LoggerFactory.getLogger(PushSenderService.class);

	/** 한 사용자의 기기들로 보낸 결과 개수. failed는 removed(구독을 지운 수)를 포함한다. */
	public record Delivery(int sent, int failed, int removed) {
	}

	private final WebPushProperties properties;
	private volatile nl.martijndwars.webpush.PushService delegate;

	public PushSenderService(WebPushProperties properties) {
		this.properties = properties;
	}

	/** 서버가 뜬 뒤 키가 없으면 한 번 알려 둔다(알림이 안 오는 가장 흔한 원인이다). 키 값은 남기지 않는다. */
	@EventListener(ApplicationReadyEvent.class)
	public void warnIfDisabled() {
		if (!isEnabled()) {
			log.warn("PUSH_DISABLED reason=NO_VAPID");
		}
	}

	/**
	 * 한 사용자의 구독 전체로 보내고 결과를 센다. 만료(404/410)·형식이 깨진 구독은 removeByEndpoint로 지운다.
	 * 로그에는 사용자 id와 개수·HTTP 상태만 남기고 구독 endpoint·키·본문은 남기지 않는다.
	 */
	public Delivery deliver(Long userId, List<PushSubscription> subscriptions, String payload, Consumer<String> removeByEndpoint) {
		int sent = 0;
		int failed = 0;
		int removed = 0;
		for (PushSubscription subscription : subscriptions) {
			PushSendResult result = send(subscription, payload);
			if (result == PushSendResult.OK) {
				sent++;
				continue;
			}
			failed++;
			if (result == PushSendResult.GONE || result == PushSendResult.INVALID) {
				removeByEndpoint.accept(subscription.getEndpoint());
				removed++;
			}
		}
		if (sent > 0) {
			log.info("PUSH_SENT userId={} count={}", userId, sent);
		}
		return new Delivery(sent, failed, removed);
	}

	public boolean isEnabled() {
		return properties.isEnabled();
	}

	public String publicKey() {
		return properties.getPublicKey();
	}

	public PushSendResult send(PushSubscription subscription, String payload) {
		if (!isEnabled()) {
			return PushSendResult.DISABLED;
		}
		if (!PushKeyCodec.isValidP256dh(PushKeyCodec.decode(subscription.getP256dh()))
				|| !PushKeyCodec.isValidAuth(PushKeyCodec.decode(subscription.getAuth()))) {
			log.warn("PUSH_FAILED status=INVALID_KEYS action=DELETE_SUBSCRIPTION");
			return PushSendResult.INVALID;
		}
		try {
			Subscription sub = new Subscription(subscription.getEndpoint(),
					new Subscription.Keys(subscription.getP256dh(), subscription.getAuth()));
			Notification notification = new Notification(sub, payload);
			HttpResponse response = delegate().send(notification);
			int status = response.getStatusLine().getStatusCode();
			if (status == 404 || status == 410) {
				log.warn("PUSH_FAILED status={} action=DELETE_SUBSCRIPTION", status);
				return PushSendResult.GONE;
			}
			if (status >= 200 && status < 300) {
				return PushSendResult.OK;
			}
			log.warn("PUSH_FAILED status={}", status);
			return PushSendResult.FAILED;
		} catch (Exception e) {
			// 예외 메시지에 endpoint가 섞일 수 있어 종류만 남긴다.
			log.warn("PUSH_FAILED status=EXCEPTION type={}", e.getClass().getSimpleName());
			return PushSendResult.FAILED;
		}
	}

	private nl.martijndwars.webpush.PushService delegate() throws Exception {
		nl.martijndwars.webpush.PushService instance = delegate;
		if (instance == null) {
			synchronized (this) {
				instance = delegate;
				if (instance == null) {
					instance = new nl.martijndwars.webpush.PushService(properties.getPublicKey(),
							properties.getPrivateKey(), properties.getSubject());
					delegate = instance;
				}
			}
		}
		return instance;
	}
}
