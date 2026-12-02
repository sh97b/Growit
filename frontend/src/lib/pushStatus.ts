/**
 * 알림 화면의 기기 상태 판단(순수 함수). 브라우저 API를 직접 부르지 않고 값을 받아서, node로 바로 테스트할 수 있다.
 */

export type PermissionState = 'granted' | 'denied' | 'default' | 'unsupported'

export type PushEnv = {
  hasNotification: boolean
  hasServiceWorker: boolean
  hasPushManager: boolean
  /** Notification.permission 값(지원하지 않으면 undefined). */
  permission?: string
}

/** 이 기기에서 알림 권한이 어떤 상태인지. 푸시를 아예 못 쓰는 환경(iPhone 브라우저 탭 등)은 unsupported. */
export function readPermission(env: PushEnv): PermissionState {
  if (!env.hasNotification || !env.hasServiceWorker || !env.hasPushManager) return 'unsupported'
  if (env.permission === 'granted') return 'granted'
  if (env.permission === 'denied') return 'denied'
  return 'default'
}

export function permissionLabel(state: PermissionState): string {
  if (state === 'granted') return '허용'
  if (state === 'denied') return '차단'
  if (state === 'default') return '미설정'
  return '지원 안 함'
}

/** iPhone·iPad(iPadOS는 Mac처럼 보이지만 터치 점이 여러 개다). */
export function isIosDevice(userAgent: string, platform: string, maxTouchPoints: number): boolean {
  if (/iP(hone|ad|od)/.test(userAgent)) return true
  return platform === 'MacIntel' && maxTouchPoints > 1
}

/** iPhone은 홈 화면에 추가한 앱(standalone)에서만 알림을 켤 수 있다. */
export function needsInstall(ios: boolean, standalone: boolean): boolean {
  return ios && !standalone
}

export const IOS_INSTALL_NOTICE = 'iPhone은 Safari 공유 버튼 → 홈 화면에 추가한 앱에서만 알림을 켤 수 있어요'

export type DeviceStatus = {
  permission: PermissionState
  subscribed: boolean
  ios: boolean
  standalone: boolean
}

/** 상태 한 줄: "알림 권한 허용 · 이 기기 연결됨 · 홈 화면 앱". */
export function statusLine(status: DeviceStatus): string {
  const parts = [`알림 권한 ${permissionLabel(status.permission)}`, status.subscribed ? '이 기기 연결됨' : '이 기기 연결 안 됨']
  if (status.ios) parts.push(status.standalone ? '홈 화면 앱' : '브라우저 탭(설치 전)')
  return parts.join(' · ')
}

export type TestResult = { status: string; sent: number; failed: number; removed: number }

/** 서버의 테스트 알림 결과를 사람이 읽는 문구로 바꾼다. */
export function describeTestResult(result: TestResult): string {
  if (result.status === 'NO_SUBSCRIPTION') return '이 기기에서 알림을 켜면 보낼 수 있어요'
  if (result.status === 'NOT_CONFIGURED') return '서버 알림 설정이 아직 없어요'
  if (result.status === 'SENT') return `테스트 알림을 보냈어요(${result.sent}개 기기)`
  const cleaned = result.removed > 0 ? ` 만료된 기기 ${result.removed}개는 정리됐어요.` : ''
  if (result.status === 'PARTIAL') return `${result.sent}개 기기로 보냈고 일부는 실패했어요.${cleaned}`
  return `알림을 보내지 못했어요.${cleaned} 잠시 후 다시 시도하거나 알림을 껐다 켜 주세요.`
}
