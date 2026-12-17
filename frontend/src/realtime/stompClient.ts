import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs'
import SockJS from 'sockjs-client'
import { getMe } from '../api/user'
import { tokenStorage } from '../auth/tokenStorage'
import { env } from '../config/env'
import type { PriceBroadcastMessage } from '../types/realtime'

type Listener = (message: PriceBroadcastMessage) => void

interface TopicEntry {
  listeners: Set<Listener>
  stompSubscription: StompSubscription | null
}

// 종목코드별로 리스너를 참조 카운팅한다 - 관심종목 페이지처럼 여러 행이
// 동시에 여러 종목을 구독해도 STOMP 클라이언트/연결은 앱 전체에 하나만
// 존재하고, 같은 종목을 구독하는 두 번째 리스너는 새 SUBSCRIBE 프레임을
// 만들지 않는다.
const topics = new Map<string, TopicEntry>()

const client = new Client({
  webSocketFactory: () => new SockJS(`${env.apiBaseUrl}/ws/stocks`),
  reconnectDelay: 5000,
  // 서버가 CONNECT 프레임의 토큰으로 ADMIN인지 검사한다(StompAdminAuthInterceptor). 재연결은 액세스 토큰(30분)이 만료된
  // 뒤에도 일어나므로, 연결할 때마다 인증이 필요한 API를 한 번 불러 만료됐으면 공용 인터셉터가 재발급하게 한다.
  beforeConnect: async () => {
    try {
      await getMe()
    } catch {
      // 서버가 잠깐 응답하지 않는 경우(배포 중 등) - 아래에서 그대로 연결을 시도하고, 실패하면 reconnectDelay 뒤에 다시 온다.
    }
    const accessToken = tokenStorage.getAccessToken()
    if (!accessToken) {
      await client.deactivate()
      return
    }
    client.connectHeaders = { Authorization: `Bearer ${accessToken}` }
  },
  onConnect: () => {
    // 최초 연결 + 재연결 시, 현재 리스너가 남아있는 모든 토픽을 다시 구독한다.
    for (const [stockCode, entry] of topics) {
      if (!entry.stompSubscription) {
        entry.stompSubscription = subscribeStomp(stockCode, entry)
      }
    }
  },
})

function subscribeStomp(stockCode: string, entry: TopicEntry): StompSubscription {
  // 점(.) 구분자 - RabbitMQ STOMP relay는 /topic/<name>의 name에 슬래시가
  // 있으면 거부한다(백엔드 PRICE_TOPIC_PREFIX 주석 참고, 2026-09-25).
  return client.subscribe(`/topic/price.${stockCode}`, (frame: IMessage) => {
    const message = JSON.parse(frame.body) as PriceBroadcastMessage
    entry.listeners.forEach((listener) => listener(message))
  })
}

/**
 * 종목 하나의 실시간 시세 구독. 반환된 함수를 호출하면 구독을 해제한다.
 * 같은 종목을 구독 중인 마지막 리스너가 해제될 때만 실제 STOMP 구독도 끊는다.
 */
export function subscribeStockPrice(stockCode: string, listener: Listener): () => void {
  if (!client.active) {
    client.activate()
  }

  let entry = topics.get(stockCode)
  if (!entry) {
    entry = { listeners: new Set(), stompSubscription: null }
    topics.set(stockCode, entry)
  }
  entry.listeners.add(listener)

  if (!entry.stompSubscription && client.connected) {
    entry.stompSubscription = subscribeStomp(stockCode, entry)
  }

  return () => {
    const current = topics.get(stockCode)
    if (!current) return
    current.listeners.delete(listener)
    if (current.listeners.size === 0) {
      current.stompSubscription?.unsubscribe()
      topics.delete(stockCode)
    }
  }
}
