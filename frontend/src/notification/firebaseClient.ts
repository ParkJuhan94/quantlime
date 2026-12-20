import { initializeApp } from 'firebase/app'
import { getMessaging, getToken, isSupported, onMessage, type Messaging, type MessagePayload } from 'firebase/messaging'
import { env } from '../config/env'

const firebaseConfig = {
  apiKey: env.firebase.apiKey,
  projectId: env.firebase.projectId,
  messagingSenderId: env.firebase.messagingSenderId,
  appId: env.firebase.appId,
}

let messagingPromise: Promise<Messaging | null> | null = null

// 브라우저가 FCM(서비스워커+Push API)을 지원하지 않으면(구형 Safari 등)
// getMessaging()이 그대로 던지므로 isSupported()로 먼저 확인한다.
async function resolveMessaging(): Promise<Messaging | null> {
  if (!env.firebase.apiKey || !(await isSupported())) {
    return null
  }
  const app = initializeApp(firebaseConfig)
  return getMessaging(app)
}

function getMessagingInstance(): Promise<Messaging | null> {
  messagingPromise ??= resolveMessaging()
  return messagingPromise
}

let swRegistrationPromise: Promise<ServiceWorkerRegistration | null> | null = null
// 활성화까지 끝난 등록을 동기적으로 꺼내 쓰기 위해 따로 들고 있는다
// (subscribePushFromGesture가 클릭 핸들러 안에서 await 없이 써야 한다).
let activeSwRegistration: ServiceWorkerRegistration | null = null

// getToken()에 맡기면 Firebase가 "/firebase-cloud-messaging-push-scope"
// 스코프로 SW를 알아서 등록하지만, 포그라운드 알림도 그 SW의
// showNotification으로 띄우기 위해(showPushNotification) 등록을 직접
// 소유한다.
async function resolveServiceWorkerRegistration(): Promise<ServiceWorkerRegistration | null> {
  if (!('serviceWorker' in navigator)) {
    return null
  }
  const registration = await navigator.serviceWorker.register('/firebase-messaging-sw.js')
  await waitUntilActive(registration)
  activeSwRegistration = registration
  return registration
}

// register() 직후엔 워커가 아직 installing 상태일 수 있고, 이때
// getToken()(내부적으로 pushManager.subscribe)을 부르면 "no active Service
// Worker" AbortError가 난다(사이트 데이터를 지우고 처음 등록할 때 재현됨).
function waitUntilActive(registration: ServiceWorkerRegistration): Promise<void> {
  if (registration.active) {
    return Promise.resolve()
  }
  const worker = registration.installing ?? registration.waiting
  if (!worker) {
    return Promise.resolve()
  }
  return new Promise((resolve) => {
    worker.addEventListener('statechange', function handleStateChange() {
      if (worker.state === 'activated') {
        worker.removeEventListener('statechange', handleStateChange)
        resolve()
      }
    })
  })
}

function getServiceWorkerRegistration(): Promise<ServiceWorkerRegistration | null> {
  swRegistrationPromise ??= resolveServiceWorkerRegistration()
  return swRegistrationPromise
}

export type PushPermission = NotificationPermission | 'unsupported'

const permissionListeners = new Set<() => void>()

/**
 * 이 기기에서 웹 푸시를 받을 수 있는지와 현재 알림 권한. iOS는 Safari 탭에선
 * Notification 자체가 없고 홈 화면에 추가한 웹앱(16.4+)에서만 생긴다.
 */
export function getPushPermission(): PushPermission {
  if (!('Notification' in window) || !('serviceWorker' in navigator) || !('PushManager' in window)) {
    return 'unsupported'
  }
  return Notification.permission
}

export function subscribePushPermission(listener: () => void): () => void {
  permissionListeners.add(listener)
  return () => permissionListeners.delete(listener)
}

/**
 * 버튼 클릭 핸들러에서 곧바로 호출할 것 - iOS 홈 화면 웹앱은 사용자 동작
 * 안에서 부른 requestPermission만 권한 창을 띄우고, 그 밖(useEffect 등)에서
 * 부르면 창 없이 무시한다(2026-12-21 iPhone PWA에서 푸시가 안 오고 설정 >
 * 알림 목록에 앱이 아예 없던 원인으로 본다). 그래서 이 함수는 첫 줄에서 바로 requestPermission을
 * 부르고, 그 앞에 다른 await를 두지 않는다. 결과가 바뀌면 구독자에게 알려
 * useFcmRegistration이 토큰 등록을 다시 시도하게 한다.
 */
export async function requestPushPermissionFromGesture(): Promise<PushPermission> {
  if (getPushPermission() === 'unsupported') {
    return 'unsupported'
  }
  const permission = await Notification.requestPermission()
  permissionListeners.forEach((listener) => listener())
  return permission
}

/**
 * 알림 권한을 요청하고(이미 허용/거부된 상태면 재요청 없이 즉시 반환)
 * FCM 토큰을 발급받는다. 미지원 브라우저/설정 누락/권한 거부 시 null.
 * 이미 권한이 허용된 상태에서 다시 호출하면(로그아웃 시 토큰 재조회 등)
 * 동일 토큰을 그대로 반환한다.
 */
export async function requestFcmToken(): Promise<string | null> {
  if (!env.firebase.apiKey || !env.firebase.vapidKey) {
    return null
  }
  const messaging = await getMessagingInstance()
  if (!messaging) {
    // 설정은 있는데 미지원이면 원인을 알 수 있게 던진다 - null로 삼키면
    // iPhone처럼 콘솔을 보기 어려운 기기에서 왜 등록이 안 됐는지 알 길이 없다.
    throw new Error('이 브라우저는 FCM을 지원하지 않습니다(isSupported=false)')
  }
  const permission = await Notification.requestPermission()
  if (permission !== 'granted') {
    return null
  }
  const swRegistration = await getServiceWorkerRegistration()
  return getToken(messaging, {
    vapidKey: env.firebase.vapidKey,
    serviceWorkerRegistration: swRegistration ?? undefined,
  })
}

/**
 * 클릭 핸들러 첫 줄에서 호출할 것 - 탭한 순간 안에서 Push API 구독을 먼저
 * 만들어 둔다. getToken()은 기존 구독이 있으면 그것을 재사용하므로, 이후
 * requestFcmToken()이 이 구독으로 토큰을 발급받는다. iPhone 웹앱은 권한을
 * 허용한 뒤에도 사용자 동작 밖(useEffect)의 구독 시도에서 토큰 등록이 되지
 * 않았다(2026-12-21) - 구독도 동작 안에서 해야 한다는 가정의 확인용 경로다.
 * 서비스워커가 아직 준비되지 않았으면 null.
 */
export function subscribePushFromGesture(): Promise<PushSubscription> | null {
  if (!activeSwRegistration || !env.firebase.vapidKey) {
    return null
  }
  return activeSwRegistration.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: base64UrlToBytes(env.firebase.vapidKey),
  })
}

function base64UrlToBytes(value: string): Uint8Array<ArrayBuffer> {
  const base64 = (value + '='.repeat((4 - (value.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/')
  const binary = atob(base64)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i)
  }
  return bytes
}

/**
 * 탭이 포그라운드(보이는 상태)일 때 도착하는 푸시를 구독한다 - 이 경우
 * 서비스워커의 onBackgroundMessage는 호출되지 않고 여기로만 전달된다.
 * 반환된 함수를 호출하면 구독을 해제한다.
 */
export async function listenForForegroundMessages(onReceive: (payload: MessagePayload) => void): Promise<() => void> {
  const messaging = await getMessagingInstance()
  if (!messaging) {
    return () => {}
  }
  return onMessage(messaging, onReceive)
}

/**
 * 포그라운드 푸시를 백그라운드와 같은 모양의 OS 알림으로 띄운다. 페이지의
 * new Notification()은 macOS 크롬에서 해당 탭이 포커스된 상태면 뜨지 않아
 * (2026-09-24 실제 확인) SW의 showNotification을 쓴다 - 클릭 처리도 SW의
 * notificationclick 하나로 통일된다. 옵션은 firebase-messaging-sw.js의
 * onBackgroundMessage와 맞출 것.
 */
export async function showPushNotification(data: Record<string, string> | undefined): Promise<void> {
  const registration = await getServiceWorkerRegistration()
  if (!registration || Notification.permission !== 'granted') {
    return
  }
  await registration.showNotification(data?.title ?? '퀀트라임', {
    body: data?.body ?? '',
    icon: '/favicon.svg',
    data: { linkUrl: data?.linkUrl },
    requireInteraction: true,
  })
}
