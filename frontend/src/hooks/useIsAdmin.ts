import { useAuth } from '../auth/useAuth'
import { useMeQuery } from './queries/useMe'

// 로그인 사용자의 관리자 여부. 화면 노출 판단 전용이다 - 실제 권한은 백엔드가 /api/admin/**와 시세 API를 ROLE_ADMIN으로
// 막는다. 시세는 토스 약관상 ADMIN만 볼 수 있어, ADMIN이 아니면 시세 요청 자체를 보내지 않는다 - 비로그인 401마다 토큰
// 재발급이 불려 nginx 제한(분당 30회)에 걸리기 때문이다.
export function useIsAdmin() {
  const { isAuthenticated } = useAuth()
  const meQuery = useMeQuery(isAuthenticated)
  return {
    // 로그아웃해도 me 캐시는 남으므로 로그인 여부를 함께 본다
    isAdmin: isAuthenticated && meQuery.data?.role === 'ADMIN',
    // 사용자 정보가 아직 오지 않아 관리자 여부를 모르는 상태(이때 곧바로 리다이렉트하면 새로고침이 항상 홈으로 튕긴다)
    isLoading: isAuthenticated && meQuery.isLoading,
  }
}
