import { apiRequest } from './api'
import { isIosDevice, readPermission, type DeviceStatus, type TestResult } from './pushStatus'

export type NotificationSettings = {
  enabled: boolean
  timeOfDay: string
  daysOfWeek: string
  notifyOnCoachArrival: boolean
}

export function fetchNotificationSettings() {
  return apiRequest<NotificationSettings>('/api/notifications/settings')
}

export function updateNotificationSettings(settings: NotificationSettings) {
  return apiRequest<NotificationSettings>('/api/notifications/settings', { method: 'PUT', body: settings })
}

export function fetchPushPublicKey() {
  return apiRequest<{ enabled: boolean; publicKey: string }>('/api/push/public-key')
}

/** 내 구독 전체로 테스트 알림 1건을 보내고 결과(상태·성공·실패·정리한 기기 수)를 받는다. */
export function sendTestPush() {
  return apiRequest<TestResult>('/api/notifications/test', { method: 'POST' })
}

/** 이 기기의 알림 권한·구독·설치 상태를 읽는다. 값 해석은 pushStatus.ts에서 한다. */
export async function readDeviceStatus(): Promise<DeviceStatus> {
  const permission = readPermission({
    hasNotification: 'Notification' in window,
    hasServiceWorker: 'serviceWorker' in navigator,
    hasPushManager: 'PushManager' in window,
    permission: 'Notification' in window ? Notification.permission : undefined,
  })
  let subscribed = false
  if (permission !== 'unsupported') {
    try {
      const registration = await navigator.serviceWorker.ready
      subscribed = (await registration.pushManager.getSubscription()) != null
    } catch {
      subscribed = false
    }
  }
  const standalone = window.matchMedia?.('(display-mode: standalone)').matches || (navigator as unknown as { standalone?: boolean }).standalone === true
  return { permission, subscribed, ios: isIosDevice(navigator.userAgent, navigator.platform, navigator.maxTouchPoints), standalone }
}

export function isPushSupported(): boolean {
  return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
}

function urlBase64ToUint8Array(base64Url: string): Uint8Array {
  const padding = '='.repeat((4 - (base64Url.length % 4)) % 4)
  const base64 = (base64Url + padding).replace(/-/g, '+').replace(/_/g, '/')
  const raw = atob(base64)
  const bytes = new Uint8Array(raw.length)
  for (let i = 0; i < raw.length; i++) {
    bytes[i] = raw.charCodeAt(i)
  }
  return bytes
}

/** 반드시 사용자 클릭 핸들러 안에서 호출한다(권한 요청이 사용자 동작 없이 뜨면 대부분 브라우저가 막는다). */
export async function enablePush(): Promise<'granted' | 'denied' | 'unsupported' | 'server-off'> {
  if (!isPushSupported()) {
    return 'unsupported'
  }
  const permission = await Notification.requestPermission()
  if (permission !== 'granted') {
    return 'denied'
  }

  const { enabled, publicKey } = await fetchPushPublicKey()
  if (!enabled) {
    return 'server-off'
  }

  const registration = await navigator.serviceWorker.ready
  const subscription =
    (await registration.pushManager.getSubscription()) ??
    (await registration.pushManager.subscribe({
      userVisibleOnly: true,
      applicationServerKey: urlBase64ToUint8Array(publicKey) as BufferSource,
    }))

  const json = subscription.toJSON()
  await apiRequest('/api/push/subscriptions', {
    method: 'POST',
    body: { endpoint: json.endpoint, keys: json.keys },
  })
  return 'granted'
}

export async function disablePush(): Promise<void> {
  if (!isPushSupported()) return
  const registration = await navigator.serviceWorker.ready
  const subscription = await registration.pushManager.getSubscription()
  if (!subscription) return
  const endpoint = subscription.endpoint
  await subscription.unsubscribe()
  await apiRequest('/api/push/subscriptions', { method: 'DELETE', body: { endpoint } })
}
