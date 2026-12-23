import { useQueryClient } from '@tanstack/react-query'
import {
  cleanupTelegram,
  cleanupVideos,
  collectTelegram,
  collectVideos,
  republishDigest,
  republishSummarize,
  republishTranscribe,
} from '../../../api/admin'
import { queryKeys } from '../../../hooks/queryKeys'
import { AdminJobPanel, type JobPanelProps } from '../AdminJobPanel'
import { CollectResultTable } from '../CollectResultTable'

const SCHEDULER_OVERLAP = '정해진 시각의 자동 실행이 돌고 있으면 거절돼요'
const ASYNC_RESULT = '응답은 보낸 건수예요. 실제 처리는 뒤에서 이어져요'

export function VideoCollectPanel(props: JobPanelProps) {
  const queryClient = useQueryClient()
  return (
    <AdminJobPanel
      {...props}
      description="채널별로 새 영상을 모아 저장하고 거르는 작업을 지금 실행합니다."
      facts={[
        ['자동 실행', '매일 7시, 12시, 19시'],
        ['겹침', SCHEDULER_OVERLAP],
      ]}
      buttonLabel="수집 실행"
      run={async () => {
        const results = await collectVideos()
        void queryClient.invalidateQueries({ queryKey: queryKeys.adminVideoChannels })
        return results
      }}
      renderResult={(results) => <CollectResultTable results={results} />}
    />
  )
}

export function VideoTranscribePanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="자막 수집을 기다리는 영상(재시도 한도 안의 실패 포함)에 이벤트를 다시 보냅니다."
      facts={[
        ['운영 서버', '유튜브가 서버 IP를 막아 자막 수집이 꺼져 있어요. 보내도 자막이 채워지지 않아요'],
        ['대신', '로컬에서 자막을 모아 올리세요. 방법은 영상 수집 화면에 있어요'],
        ['결과', ASYNC_RESULT],
      ]}
      buttonLabel="재발행"
      run={republishTranscribe}
      renderResult={(count) => <p>{count}건 발행했어요. 운영에서는 자막이 채워지지 않아요.</p>}
    />
  )
}

export function VideoSummarizePanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="자막이 끝난 영상(재시도 한도 안의 실패 포함)에 요약 이벤트를 다시 보냅니다."
      facts={[
        ['영향', 'Gemini 하루 쿼터를 써요. 텔레그램 다이제스트와 함께 쓰는 쿼터예요'],
        ['결과', ASYNC_RESULT],
      ]}
      buttonLabel="재발행"
      confirm={{
        title: 'AI 요약 이벤트를 재발행할까요?',
        description:
          '요약 대상이 많으면 Gemini 호출 쿼터를 많이 쓰게 돼요. 하루 쿼터는 텔레그램 다이제스트와 함께 씁니다.',
      }}
      run={republishSummarize}
      renderResult={(count) => <p>{count}건 발행했어요.</p>}
    />
  )
}

export function VideoCleanupPanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="발행일이 14일을 넘은 영상을 지금 삭제합니다. 되돌릴 수 없어요."
      facts={[
        ['지워지는 것', '영상과 그 자막, 요약, 종목 태그'],
        ['겹침', SCHEDULER_OVERLAP],
      ]}
      buttonLabel="영구 삭제"
      tone="danger"
      confirm={{
        title: '14일이 지난 영상 데이터를 삭제할까요?',
        description: '영상, 자막, 요약, 종목 태그가 함께 삭제되고 되돌릴 수 없어요.',
      }}
      run={cleanupVideos}
      renderResult={(count) => <p>{count}건 삭제했어요.</p>}
    />
  )
}

export function TelegramCollectPanel(props: JobPanelProps) {
  const queryClient = useQueryClient()
  return (
    <AdminJobPanel
      {...props}
      description="채널별로 새 글을 모아 저장하고 거르는 작업을 지금 실행합니다."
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
        ['영향', 'Gemini 하루 쿼터를 써요. 유튜브 요약과 함께 쓰는 쿼터예요'],
        ['결과', ASYNC_RESULT],
      ]}
      buttonLabel="재발행"
      confirm={{
        title: '다이제스트 생성 이벤트를 재발행할까요?',
        description:
          'Gemini 호출 쿼터를 써요. 하루 쿼터는 유튜브 요약과 함께 쓰고, 다이제스트 재생성은 하루 3회까지가 기준이에요.',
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
      description="발행일이 14일을 넘은 텔레그램 글을 지금 삭제합니다. 되돌릴 수 없어요."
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
