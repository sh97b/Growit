// 실행: node --test src/lib/pushStatus.test.mjs (Node 22.18+/24의 타입 제거 기능으로 .ts를 바로 읽는다)
import assert from 'node:assert/strict'
import test from 'node:test'
import { describeTestResult, isIosDevice, needsInstall, permissionLabel, readPermission, statusLine } from './pushStatus.ts'

const full = { hasNotification: true, hasServiceWorker: true, hasPushManager: true }

test('권한 상태를 허용·차단·미설정·지원 안 함으로 나눈다', () => {
  assert.equal(readPermission({ ...full, permission: 'granted' }), 'granted')
  assert.equal(readPermission({ ...full, permission: 'denied' }), 'denied')
  assert.equal(readPermission({ ...full, permission: 'default' }), 'default')
  assert.equal(readPermission({ ...full, hasPushManager: false, permission: 'granted' }), 'unsupported')
  assert.equal(readPermission({ hasNotification: false, hasServiceWorker: true, hasPushManager: true }), 'unsupported')
  assert.equal(permissionLabel('default'), '미설정')
})

test('iPhone은 홈 화면 앱이 아니면 설치가 필요하다', () => {
  assert.equal(isIosDevice('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X)', 'iPhone', 5), true)
  assert.equal(isIosDevice('Mozilla/5.0 (Macintosh; Intel Mac OS X)', 'MacIntel', 5), true)
  assert.equal(isIosDevice('Mozilla/5.0 (Macintosh; Intel Mac OS X)', 'MacIntel', 0), false)
  assert.equal(isIosDevice('Mozilla/5.0 (Linux; Android 14)', 'Linux armv8l', 5), false)
  assert.equal(needsInstall(true, false), true)
  assert.equal(needsInstall(true, true), false)
  assert.equal(needsInstall(false, false), false)
})

test('상태 한 줄', () => {
  assert.equal(statusLine({ permission: 'granted', subscribed: true, ios: false, standalone: false }), '알림 권한 허용 · 이 기기 연결됨')
  assert.equal(statusLine({ permission: 'unsupported', subscribed: false, ios: true, standalone: false }), '알림 권한 지원 안 함 · 이 기기 연결 안 됨 · 브라우저 탭(설치 전)')
})

test('테스트 알림 결과 문구', () => {
  assert.equal(describeTestResult({ status: 'NO_SUBSCRIPTION', sent: 0, failed: 0, removed: 0 }), '이 기기에서 알림을 켜면 보낼 수 있어요')
  assert.equal(describeTestResult({ status: 'NOT_CONFIGURED', sent: 0, failed: 0, removed: 0 }), '서버 알림 설정이 아직 없어요')
  assert.equal(describeTestResult({ status: 'SENT', sent: 2, failed: 0, removed: 0 }), '테스트 알림을 보냈어요(2개 기기)')
  assert.match(describeTestResult({ status: 'PARTIAL', sent: 1, failed: 1, removed: 1 }), /만료된 기기 1개는 정리됐어요/)
  assert.match(describeTestResult({ status: 'FAILED', sent: 0, failed: 1, removed: 0 }), /보내지 못했어요/)
})
