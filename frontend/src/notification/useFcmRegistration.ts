import { useEffect, useSyncExternalStore } from 'react'
import { useNavigate } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import { useAuth } from '../auth/useAuth'
import { registerFcmToken } from '../api/notification'
import {
  getPushPermission,
  listenForForegroundMessages,
  requestFcmToken,
  showPushNotification,
  subscribePushFromGesture,
  subscribePushPermission,
} from './firebaseClient'
import { queryKeys } from '../hooks/queryKeys'

export type DevicePushRegistration =
  { status: 'idle' | 'registering' | 'registered' } | { status: 'failed'; error: string }

// 이 기기의 토큰 등록 결과 - 권한은 허용됐는데 등록이 실패한 경우를 알림함
// 배너(NotificationBell)에 오류 문구와 함께 보여 주기 위해 모듈 단위로 둔다.
let deviceRegistration: DevicePushRegistration = { status: 'idle' }
let retryVersion = 0
let lastSubscribeError: string | null = null
const registrationListeners = new Set<() => void>()

function setDeviceRegistration(next: DevicePushRegistration) {
  deviceRegistration = next
  registrationListeners.forEach((listener) => listener())
}

function subscribeDeviceRegistration(listener: () => void): () => void {
  registrationListeners.add(listener)
  return () => registrationListeners.delete(listener)
}

function describeError(error: unknown): string {
  if (error instanceof Error) {
    return error.name && error.name !== 'Error' ? `${error.name}: ${error.message}` : error.message
  }
  return String(error)
}

export function useDevicePushRegistration(): DevicePushRegistration {
  return useSyncExternalStore(subscribeDeviceRegistration, () => deviceRegistration)
}

function useRetryVersion(): number {
  return useSyncExternalStore(subscribeDeviceRegistration, () => retryVersion)
}

/**
 * 알림함 배너의 "다시 시도" 클릭 핸들러. 첫 줄에서 바로 Push 구독을 만들고
 * (subscribePushFromGesture 주석 참고), 끝나면 등록 effect를 다시 돌린다.
 * 구독이 실패해도 getToken이 기존 구독으로 성공할 수 있어 재시도는 한다.
 */
export function retryPushRegistrationFromGesture(): void {
  const subscription = subscribePushFromGesture()
  setDeviceRegistration({ status: 'registering' })
  void (async () => {
    lastSubscribeError = subscription ? null : '서비스워커가 아직 준비되지 않았습니다'
    if (subscription) {
      try {
        await subscription
      } catch (error) {
        lastSubscribeError = describeError(error)
      }
    }
    retryVersion += 1
    registrationListeners.forEach((listener) => listener())
  })()
}

/** 알림 권한 상태를 구독한다 - 알림함 배너(NotificationBell)에서 허용하면 바로 바뀐다. */
export function useNotificationPermission() {
  return useSyncExternalStore(subscribePushPermission, getPushPermission)
}

/**
 * 로그인 상태가 될 때마다(최초 로그인, 새로고침 후 세션 복원 등) 알림
 * 권한을 요청하고 발급받은 토큰을 서버에 등록한다. Firebase 설정이 아직
 * 없거나(VITE_FIREBASE_* 미설정) 권한을 거부하면 스킵된다 - 인앱 알림함은
 * 푸시 토큰 등록 여부와 무관하게 동작한다.
 *
 * 탭이 포그라운드일 때 도착하는 푸시는 서비스워커의 onBackgroundMessage가
 * 아니라 여기(onMessage)로 오므로, 같은 모양의 알림을 직접 띄운다.
 */
export function useFcmRegistration() {
  const { isAuthenticated } = useAuth()
  // 권한이 바뀌면(알림함 배너로 허용) 아래 등록 effect를 다시 돌린다 - iOS는
  // 로그인 시점의 자동 요청이 무시되므로 이 재시도가 유일한 등록 경로다.
  const permission = useNotificationPermission()
  // 알림함 배너의 "다시 시도"가 올리는 값 - 바뀌면 등록을 처음부터 다시 한다.
  const retry = useRetryVersion()
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  // 알림 클릭 시 서비스워커가 이 탭을 포커스한 뒤 보내는 이동 요청
  // (firebase-messaging-sw.js notificationclick 참고).
  useEffect(() => {
    if (!('serviceWorker' in navigator)) {
      return
    }
    function handleMessage(event: MessageEvent) {
      if (event.data?.type === 'NOTIFICATION_NAVIGATE' && typeof event.data.linkUrl === 'string') {
        navigate(event.data.linkUrl)
      }
    }
    navigator.serviceWorker.addEventListener('message', handleMessage)
    return () => navigator.serviceWorker.removeEventListener('message', handleMessage)
  }, [navigate])

  useEffect(() => {
    if (!isAuthenticated) {
      return
    }
    let cancelled = false
    let unsubscribeForeground: (() => void) | undefined

    void (async () => {
      try {
        const token = await requestFcmToken()
        if (!token || cancelled) {
          if (!token) {
            setDeviceRegistration({ status: 'idle' })
          }
          return
        }
        await registerFcmToken({ token, deviceInfo: navigator.userAgent })
        setDeviceRegistration({ status: 'registered' })
        if (cancelled) {
          return
        }
        unsubscribeForeground = await listenForForegroundMessages((payload) => {
          void showPushNotification(payload.data)
          // 배지 카운트를 60초 폴링까지 기다리지 않고 바로 갱신한다.
          void queryClient.invalidateQueries({ queryKey: queryKeys.notificationsAll })
        })
        // 리스너 등록을 기다리는 사이 언마운트됐으면 바로 해제한다.
        if (cancelled) {
          unsubscribeForeground()
        }
      } catch (error) {
        // 권한 거부/미지원 브라우저는 위에서 null로 걸러지므로 여기로 오는
        // 건 예상 밖 실패뿐이다 - 조용히 삼키면 원인 추적이 불가능했다.
        console.warn('[FCM] 푸시 알림 등록 실패:', error)
        const reason = describeError(error)
        setDeviceRegistration({
          status: 'failed',
          error: lastSubscribeError ? `구독: ${lastSubscribeError} / 토큰: ${reason}` : reason,
        })
      }
    })()

    return () => {
      cancelled = true
      unsubscribeForeground?.()
    }
  }, [isAuthenticated, permission, retry, queryClient])
}
