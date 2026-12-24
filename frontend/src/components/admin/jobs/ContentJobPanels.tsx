import { useQueryClient } from '@tanstack/react-query'
import { cleanupTelegram, collectTelegram, republishDigest } from '../../../api/admin'
import { queryKeys } from '../../../hooks/queryKeys'
import { AdminJobPanel, type JobPanelProps } from '../AdminJobPanel'
import { CollectResultTable } from '../CollectResultTable'

const SCHEDULER_OVERLAP = '정해진 시각의 자동 실행이 돌고 있으면 거절돼요'
const ASYNC_RESULT = '응답은 보낸 건수예요. 실제 처리는 뒤에서 이어져요'

export function TelegramCollectPanel(props: JobPanelProps) {
  const queryClient = useQueryClient()
  return (
    <AdminJobPanel
      {...props}
      description="채널별로 새 글을 모아 저장하고 거르는 작업을 지금 실행해요."
      facts={[
        ['자동 실행', '매시 정각'],
        ['겹침', SCHEDULER_OVERLAP],
      ]}
      buttonLabel="수집 실행"
      run={async () => {
        const results = await collectTelegram()
        void queryClient.invalidateQueries({ queryKey: queryKeys.adminTelegramChannels })
        return results
      }}
      renderResult={(results) => <CollectResultTable results={results} />}
    />
  )
}

export function TelegramDigestPanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="채널별 오늘자 다이제스트 생성 이벤트를 지금 다시 보냅니다."
      facts={[
        ['자동 실행', '매일 8시 30분, 13시 30분, 20시 5분'],
        ['영향', 'Gemini 하루 쿼터를 써요'],
        ['결과', ASYNC_RESULT],
      ]}
      buttonLabel="재발행"
      confirm={{
        title: '다이제스트 생성 이벤트를 재발행할까요?',
        description: 'Gemini 호출 쿼터를 써요. 다이제스트 재생성은 하루 3회까지가 기준이에요.',
      }}
      run={republishDigest}
      renderResult={(count) => <p>{count}건 발행했어요.</p>}
    />
  )
}

export function TelegramCleanupPanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="발행일이 14일을 넘은 텔레그램 글을 지금 삭제해요. 되돌릴 수 없어요."
      facts={[
        ['지워지는 것', '글과 다이제스트, 종목 태그'],
        ['겹침', SCHEDULER_OVERLAP],
      ]}
      buttonLabel="영구 삭제"
      tone="danger"
      confirm={{
        title: '14일이 지난 텔레그램 데이터를 삭제할까요?',
        description: '글, 다이제스트, 종목 태그가 함께 삭제되고 되돌릴 수 없어요.',
      }}
      run={cleanupTelegram}
      renderResult={(result) => (
        <p>
          글 {result.deletedPostCount}건, 다이제스트 {result.deletedDigestCount}건을 삭제했어요.
        </p>
      )}
    />
  )
}
