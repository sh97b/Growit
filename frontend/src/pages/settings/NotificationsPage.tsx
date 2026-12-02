import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Note } from '../../components/Note'
import { SettingsPage, SettingsRow } from '../../components/PageLayout'
import { Switch } from '../../components/Switch'
import { InfoIcon } from '../../components/icons'
import { ApiError } from '../../lib/api'
import { IOS_INSTALL_NOTICE, describeTestResult, needsInstall, statusLine } from '../../lib/pushStatus'
import { pickClass } from '../../lib/recordForm'
import {
  disablePush,
  enablePush,
  fetchNotificationSettings,
  readDeviceStatus,
  sendTestPush,
  updateNotificationSettings,
  type NotificationSettings,
} from '../../lib/push'

const PRESETS: { label: string; time: string }[] = [
  { label: '아침', time: '08:00' },
  { label: '점심', time: '12:30' },
  { label: '저녁', time: '19:00' },
  { label: '자기 전', time: '22:00' },
]

const WEEKDAY_LABELS = ['월', '화', '수', '목', '금', '토', '일']

/** 기기 상태 한 줄과 "테스트 알림 보내기". 알림이 켜져 있든 아니든 같은 자리에서 진단할 수 있다. */
function PushDiagnostics() {
  const queryClient = useQueryClient()
  const deviceQuery = useQuery({ queryKey: ['push', 'device'], queryFn: readDeviceStatus })
  const [message, setMessage] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const status = deviceQuery.data

  async function handleTest() {
    setMessage(null)
    setBusy(true)
    try {
      setMessage(describeTestResult(await sendTestPush()))
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : '지금은 보낼 수 없어요.')
    } finally {
      setBusy(false)
      // 만료된 기기가 정리됐을 수 있어 이 기기의 구독 상태를 다시 읽는다.
      await queryClient.invalidateQueries({ queryKey: ['push', 'device'] })
    }
  }

  return (
    <section aria-label="알림 진단" className="ui-card flex flex-col gap-2 lg:max-w-xl">
      <h2 className="t-section">이 기기 알림 상태</h2>
      {status ? <p className="t-sub text-ink-2">{statusLine(status)}</p> : <p className="t-sub text-ink-2">상태를 확인하고 있어요</p>}
      {status && needsInstall(status.ios, status.standalone) ? <Note variant="calm">{IOS_INSTALL_NOTICE}</Note> : null}
      {status?.permission === 'denied' ? <Note variant="sand">브라우저 알림 권한이 꺼져 있어요. 브라우저 설정에서 이 사이트의 알림을 허용해 주세요.</Note> : null}
      <div className="flex flex-wrap items-center gap-3">
        <button type="button" onClick={handleTest} disabled={busy} className="ui-btn ui-btn--secondary">
          {busy ? '보내는 중이에요' : '테스트 알림 보내기'}
        </button>
      </div>
      <div role="status" aria-live="polite">
        {message ? <p className="t-sub text-ink">{message}</p> : null}
      </div>
    </section>
  )
}

export function NotificationsPage() {
  const queryClient = useQueryClient()
  const [advancedOpen, setAdvancedOpen] = useState(false)
  const [permissionState, setPermissionState] = useState<'idle' | 'denied' | 'unsupported' | 'server-off'>('idle')

  const settingsQuery = useQuery({ queryKey: ['notifications', 'settings'], queryFn: fetchNotificationSettings })

  const mutation = useMutation({
    mutationFn: (next: NotificationSettings) => updateNotificationSettings(next),
    onSuccess: (data) => queryClient.setQueryData(['notifications', 'settings'], data),
  })

  if (settingsQuery.isLoading || !settingsQuery.data) {
    return null
  }

  const settings = settingsQuery.data

  function save(partial: Partial<NotificationSettings>) {
    mutation.mutate({ ...settings, ...partial })
  }

  async function handleEnable() {
    setPermissionState('idle')
    const result = await enablePush()
    if (result === 'granted') {
      save({ enabled: true })
    } else {
      setPermissionState(result)
    }
    await queryClient.invalidateQueries({ queryKey: ['push', 'device'] })
  }

  async function handleDisableAll() {
    await disablePush()
    save({ enabled: false })
    await queryClient.invalidateQueries({ queryKey: ['push', 'device'] })
  }

  function toggleDay(index: number) {
    const chars = settings.daysOfWeek.split('')
    chars[index] = chars[index] === '1' ? '0' : '1'
    save({ daysOfWeek: chars.join('') })
  }

  if (!settings.enabled) {
    return (
      <SettingsPage title="알림 설정">
        <div className="flex flex-col items-start gap-4 pt-6">
          <span className="flex h-14 w-14 items-center justify-center rounded-2xl bg-[color-mix(in_srgb,var(--color-base)_12%,white)] text-base-ink">
            <InfoIcon width={28} height={28} />
          </span>
          <p className="text-card-title">알림을 받아 볼까요?</p>
          <p className="text-body-min text-ink-2">하루 한 번, 정한 시간에만 알려요. 안 쓴 날을 알려주는 알림은 보내지 않아요.</p>

          {permissionState === 'denied' ? (
            <Note variant="sand">브라우저 알림 권한이 꺼져 있어요. 브라우저 설정에서 이 사이트의 알림을 허용해 주세요.</Note>
          ) : null}
          {permissionState === 'server-off' ? <Note variant="calm">서버 알림 설정이 아직 없어요.</Note> : null}
          {permissionState === 'unsupported' ? <Note variant="calm">이 브라우저에서는 알림을 켤 수 없어요. iPhone은 홈 화면에 추가한 앱에서 열어 주세요.</Note> : null}

          <button
            type="button"
            onClick={handleEnable}
            className="inline-flex min-h-11 w-full items-center justify-center rounded-lg bg-base px-5 text-body-min font-medium text-white lg:w-fit"
          >
            알림 받기
          </button>
          <PushDiagnostics />
        </div>
      </SettingsPage>
    )
  }

  return (
    <SettingsPage title="알림 설정">
      <div className="flex flex-col">
        <SettingsRow label="알림 받기">
          <Switch checked={settings.enabled} onChange={handleDisableAll} label="알림 받기" />
        </SettingsRow>

        <SettingsRow label="몇 시에 알려드릴까요?">
          <div className="flex flex-col items-start gap-2.5 lg:items-end">
            <div className="flex flex-wrap gap-2 lg:justify-end">
              {PRESETS.map((preset) => (
                <button
                  key={preset.time}
                  type="button"
                  aria-pressed={settings.timeOfDay === preset.time}
                  onClick={() => save({ timeOfDay: preset.time })}
                  className={pickClass(settings.timeOfDay === preset.time)}
                >
                  {preset.label}
                </button>
              ))}
            </div>
            <div className="flex items-center gap-2.5">
              <label htmlFor="exact-time" className="t-sub text-ink-2">
                정확한 시간
              </label>
              <input
                id="exact-time"
                type="time"
                value={settings.timeOfDay}
                onChange={(event) => save({ timeOfDay: event.target.value })}
                className="h-11 w-[8.75rem] rounded-lg border border-input bg-white px-3 text-body-min text-ink outline-none focus:border-base"
              />
            </div>
          </div>
        </SettingsRow>
      </div>

      <button
        type="button"
        onClick={() => setAdvancedOpen((open) => !open)}
        aria-expanded={advancedOpen}
        className="inline-flex min-h-11 w-fit items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
      >
        고급 설정 {advancedOpen ? '접기' : ''}
      </button>

      {advancedOpen ? (
        <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
          <div className="flex flex-col gap-2">
            <span className="t-sub font-medium text-ink">요일</span>
            <div className="flex flex-wrap gap-1.5">
              {WEEKDAY_LABELS.map((label, index) => (
                <button
                  key={label}
                  type="button"
                  aria-pressed={settings.daysOfWeek[index] === '1'}
                  onClick={() => toggleDay(index)}
                  className={pickClass(settings.daysOfWeek[index] === '1')}
                >
                  {label}
                </button>
              ))}
            </div>
          </div>

          <div className="flex flex-col gap-4">
            <div className="flex flex-col gap-1 rounded-xl bg-surface p-4">
              <span className="t-sub text-ink-2">알림 문구</span>
              <p className="text-ink">오늘 한 줄 남기고 싶을 때 열어 보세요.</p>
            </div>
            <div className="flex min-h-11 items-center justify-between gap-3">
              <span>새 회고가 도착하면 알려 주기</span>
              <Switch
                checked={settings.notifyOnCoachArrival}
                onChange={() => save({ notifyOnCoachArrival: !settings.notifyOnCoachArrival })}
                label="새 회고가 도착하면 알려 주기"
              />
            </div>
          </div>
        </div>
      ) : null}

      <PushDiagnostics />

      <div className="flex flex-wrap items-center gap-3 border-t border-line pt-4">
        <button type="button" onClick={handleDisableAll} className="inline-flex min-h-11 items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]">
          알림 모두 끄기
        </button>
      </div>
    </SettingsPage>
  )
}
