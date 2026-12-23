import { useState } from 'react'
import {
  backfillFlowScores,
  backfillInvestorTrading,
  backfillRegularClose,
  rebuildScores,
  refreshInvestorTrading,
  refreshPricesAndScores,
  repairAdjustedPrices,
  resettlePrices,
  syncDomesticStockMaster,
  syncOverseasStockMaster,
} from '../../../api/admin'
import type { PriceRepairMarket } from '../../../types/admin'
import { INVESTOR_TRADING_BACKFILL, parseBackfillDays } from '../../../utils/adminInvestorTrading'
import { AdminJobPanel, type JobPanelProps } from '../AdminJobPanel'
import { BatchStartedResult } from '../BatchStartedResult'
import { CheckField, SelectField, TextField } from './fields'

const MARKET_OPTIONS: { value: PriceRepairMarket; label: string }[] = [
  { value: 'all', label: '국내와 해외 모두' },
  { value: 'domestic', label: '국내만' },
  { value: 'overseas', label: '해외만' },
]

const REFRESH_DEFERRED = '도는 동안 15:36 정기 갱신은 미뤄졌다가 끝난 뒤 이어서 시작'
const TRADING_PROGRESS = '배치가 아니라 실행 이력에 남지 않아요. 서버 로그로 확인하세요'

function splitCodes(raw: string): string[] {
  return raw
    .split(/[\s,]+/)
    .map((code) => code.trim())
    .filter(Boolean)
}

export function DomesticStockPanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="국내 신규 상장과 상장 폐지를 반영합니다."
      buttonLabel="국내 동기화"
      run={syncDomesticStockMaster}
    />
  )
}

export function OverseasStockPanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="NASDAQ과 NYSE 종목을 동기화합니다."
      buttonLabel="해외 동기화"
      run={syncOverseasStockMaster}
    />
  )
}

export function PriceResettlePanel(props: JobPanelProps) {
  const [market, setMarket] = useState<PriceRepairMarket>('all')
  const [from, setFrom] = useState('')
  return (
    <AdminJobPanel
      {...props}
      description="장중 값이 종가로 굳었을 때, 기간 안의 가격을 다시 받아 덮어씁니다."
      facts={[
        ['대상', `전 상장 종목, ${from || '시작일'}부터 오늘까지`],
        ['영향', REFRESH_DEFERRED],
        ['이어지는 작업', '국내 정규장 종가까지 자동으로 다시 확정'],
      ]}
      buttonLabel="재확정 실행"
      disabled={!from}
      confirm={{
        title: '가격을 다시 조회해 덮어쓸까요?',
        description: `${from}부터 오늘까지 전 상장 종목을 다시 조회해요. 25분 넘게 걸리고 외부 시세 호출을 많이 써요. 배치로 돌아서 화면을 닫아도 계속됩니다.`,
      }}
      run={() => resettlePrices(market, from)}
      renderResult={(text) => <BatchStartedResult text={text} />}
    >
      <SelectField
        id="data-resettle-market"
        label="시장"
        value={market}
        onChange={(value) => setMarket(value as PriceRepairMarket)}
      >
        {MARKET_OPTIONS.map((option) => (
          <option key={option.value} value={option.value}>
            {option.label}
          </option>
        ))}
      </SelectField>
      <TextField id="data-resettle-from" label="시작일" type="date" value={from} onChange={setFrom} />
    </AdminJobPanel>
  )
}

export function PriceRepairPanel(props: JobPanelProps) {
  const [from, setFrom] = useState('')
  const [dryRun, setDryRun] = useState(true)
  return (
    <AdminJobPanel
      {...props}
      description="액면 분할이나 병합으로 종가가 가격제한폭을 넘어 튄 종목을 찾습니다. 점검만 하는 모드가 기본이고, 끄면 걸린 종목의 가격을 전 구간 다시 채웁니다."
      facts={[
        ['대상', `국내 종목, ${from || '시작일'}부터 오늘까지`],
        ['이어지는 작업', '복구한 종목은 종가 확정이 풀려요. 결과의 종목 코드로 "정규장 종가 확정"을 실행하세요'],
      ]}
      buttonLabel={dryRun ? '점검 실행' : '복구 실행'}
      disabled={!from}
      tone={dryRun ? 'default' : 'danger'}
      confirm={
        dryRun
          ? undefined
          : {
              title: '걸린 종목을 전 구간 다시 채울까요?',
              description:
                '점검 모드를 껐어요. 가격 제한폭을 넘은 종목의 과거 가격을 전부 다시 받아 덮어써요. 그 종목들은 정규장 종가 확정이 전 구간 풀리니, 끝나면 결과의 종목 코드로 "정규장 종가 확정"을 다시 실행하세요.',
            }
      }
      // 결과를 본 뒤 점검 모드를 바꿔도 안내가 뒤집히지 않게 실행 당시의 모드를 함께 담는다
      run={async () => ({ jumps: await repairAdjustedPrices(from, dryRun), repaired: !dryRun })}
      renderResult={({ jumps, repaired }) =>
        jumps.length === 0 ? (
          <p>튄 종목이 없어요.</p>
        ) : (
          <ul className="flex flex-col gap-1">
            <li className="text-xs text-gray-400">{jumps.length}건 발견</li>
            {repaired && (
              <li className="font-semibold text-gray-900">
                다음 단계: 아래 종목 코드로 "정규장 종가 확정"을 실행하세요.
              </li>
            )}
            {jumps.map((jump) => (
              <li key={`${jump.stockCode}-${jump.tradeDate}`}>
                {jump.stockCode} · {jump.tradeDate} · {jump.previousClose.toLocaleString()} →{' '}
                {jump.close.toLocaleString()} (×{jump.ratio.toFixed(2)})
              </li>
            ))}
          </ul>
        )
      }
    >
      <TextField id="data-repair-from" label="시작일" type="date" value={from} onChange={setFrom} />
      <CheckField id="data-repair-dry-run" label="점검만 하기(복구하지 않음)" checked={dryRun} onChange={setDryRun} />
    </AdminJobPanel>
  )
}

export function RegularClosePanel(props: JobPanelProps) {
  const [codes, setCodes] = useState('')
  const [rawDays, setRawDays] = useState('')
  const days = rawDays.trim() === '' ? undefined : Number(rawDays)
  const targets = splitCodes(codes)
  return (
    <AdminJobPanel
      {...props}
      description="아직 확정되지 않은 국내 종가를 1분봉으로 정규장 마감가에 맞춥니다. 전종목은 오래 걸리니 먼저 종목 몇 개로 확인하세요."
      facts={[
        ['대상', targets.length > 0 ? `국내 ${targets.length}종목` : '국내 전종목'],
        ['영향', REFRESH_DEFERRED],
        ['다시 실행', '확정된 행은 건너뛰어 안전해요. 끊기면 실행 이력에서 이어서 실행할 수 있어요'],
      ]}
      buttonLabel="종가 확정 실행"
      disabled={days !== undefined && (!Number.isInteger(days) || days < 1)}
      confirm={
        targets.length > 0
          ? undefined
          : {
              title: '국내 전종목을 소급 확정할까요?',
              description:
                '약 1.5시간이 걸려요. 배치로 돌아서 화면을 닫아도 계속됩니다. 서버를 막 켠 직후라면 따라잡기 작업이 끝난 뒤에 실행하고, 끝나면 한 번 더 실행하세요.',
            }
      }
      run={() => backfillRegularClose(targets, days)}
      renderResult={(text) => <BatchStartedResult text={text} />}
    >
      <TextField
        id="data-backfill-codes"
        label="종목 코드(선택, 쉼표나 공백으로 구분)"
        value={codes}
        onChange={setCodes}
        placeholder="비우면 국내 전종목"
      />
      <TextField
        id="data-backfill-days"
        label="최근 며칠(선택)"
        type="number"
        min={1}
        value={rawDays}
        onChange={setRawDays}
        placeholder="비우면 20일"
      />
    </AdminJobPanel>
  )
}

export function RefreshPanel(props: JobPanelProps) {
  const [rawCode, setRawCode] = useState('')
  const code = rawCode.trim()
  return (
    <AdminJobPanel
      {...props}
      description="마지막 저장일 다음 날부터 오늘까지 비어 있는 가격과 점수를 채웁니다."
      facts={[
        ['대상', code ? `${code} 한 종목` : '국내와 해외 전종목(약 9천 개)'],
        ['진행', code ? '끝날 때까지 이 화면에서 기다려요' : '배치로 돌아서 화면을 닫아도 계속돼요'],
      ]}
      viaBatch={!code}
      buttonLabel="채우기 실행"
      confirm={
        code
          ? undefined
          : {
              title: '전종목을 채울까요?',
              description:
                '국내와 해외 약 9천 종목이라 1시간 넘게 걸리고 외부 시세 호출을 많이 써요. 배치로 돌아서 화면을 닫아도 계속됩니다.',
            }
      }
      run={() => refreshPricesAndScores(code || undefined)}
      renderResult={(text) => <BatchStartedResult text={text} />}
    >
      <TextField
        id="data-refresh-code"
        label="종목 코드(선택)"
        value={rawCode}
        onChange={setRawCode}
        placeholder="비우면 전종목"
      />
    </AdminJobPanel>
  )
}

export function ScoreRebuildPanel(props: JobPanelProps) {
  const [from, setFrom] = useState('')
  return (
    <AdminJobPanel
      {...props}
      description="전 상장 종목의 점수를 다시 계산해 선택한 날짜 이후를 덮어씁니다. 이전 값으로 되돌릴 수 없어요."
      facts={[
        ['대상', `전 상장 종목, ${from || '시작일'}부터`],
        ['영향', '도는 동안에도 기존 점수가 보이고, 15:36 정기 갱신은 시작되지 않아요'],
        ['이어지는 작업', '가격과 점수 채우기가 자동으로 실행돼 그날 가격과 순위까지 반영'],
      ]}
      buttonLabel="재구성 실행"
      tone="danger"
      disabled={!from}
      confirm={{
        title: '점수를 다시 계산해 덮어쓸까요?',
        description: `${from} 이후 점수를 새 값으로 바꿔요. 이전 값으로 되돌릴 수 없어요. 계산이 중간에 실패하면 이전 값과 새 값이 섞여 있게 되지만, 실행 이력에서 이어서 실행할 수 있어요.`,
      }}
      run={() => rebuildScores(from)}
      renderResult={(text) => <BatchStartedResult text={text} />}
    >
      <TextField id="data-rebuild-from" label="시작일" type="date" value={from} onChange={setFrom} />
    </AdminJobPanel>
  )
}

export function TradingRefreshPanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="종목별 투자자 매매동향을 다시 받아 새 날짜는 저장하고, 잠정에서 확정으로 바뀐 값은 덮어씁니다."
      facts={[
        ['대상', '국내 전 종목, 최근 20거래일'],
        ['겹침', '다른 수급 이력 작업이 돌고 있으면 시작하지 않아요'],
        ['진행', TRADING_PROGRESS],
      ]}
      buttonLabel="갱신 실행"
      run={refreshInvestorTrading}
    />
  )
}

export function TradingBackfillPanel(props: JobPanelProps) {
  const [rawDays, setRawDays] = useState('')
  const days = parseBackfillDays(rawDays)
  const shownDays = days ?? INVESTOR_TRADING_BACKFILL.default
  return (
    <AdminJobPanel
      {...props}
      description="국내 전 종목의 과거 수급 이력을 받아 저장합니다. 수급 점수를 과거로 채우기 전에 먼저 끝내 두세요."
      facts={[
        ['대상', `국내 전 종목, 최근 ${shownDays}거래일`],
        ['다시 실행', '이미 저장된 행은 건너뛰어 안전해요'],
        ['겹침', '다른 수급 이력 작업이 돌고 있으면 시작하지 않아요'],
        ['진행', TRADING_PROGRESS],
      ]}
      buttonLabel="백필 실행"
      disabled={days === null}
      confirm={{
        title: '수급 이력을 과거까지 받을까요?',
        description: `국내 전 종목을 ${shownDays}거래일치까지 받아요. 400건 기준 약 26분이 걸리고 외부 시세 호출을 많이 써요. 화면을 닫아도 서버에서는 계속 진행돼요.`,
      }}
      run={() => backfillInvestorTrading(days ?? undefined)}
    >
      <TextField
        id="data-trading-days"
        label={`거래일 수(선택, ${INVESTOR_TRADING_BACKFILL.min}~${INVESTOR_TRADING_BACKFILL.max})`}
        type="number"
        min={INVESTOR_TRADING_BACKFILL.min}
        max={INVESTOR_TRADING_BACKFILL.max}
        value={rawDays}
        onChange={setRawDays}
        placeholder={`비우면 ${INVESTOR_TRADING_BACKFILL.default}일`}
      />
    </AdminJobPanel>
  )
}

export function FlowScorePanel(props: JobPanelProps) {
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  return (
    <AdminJobPanel
      {...props}
      description="선택한 기간의 종목별 수급 점수를 계산해 저장합니다. 매일 저녁 그날치는 자동으로 계산되니, 과거를 채우거나 수급을 다시 받은 뒤에만 쓰세요."
      facts={[
        ['먼저 할 일', '점수 하나에 앞선 수급 약 120거래일이 필요해요. 수급 이력이 채워져 있어야 해요'],
        ['다시 실행', '있는 날짜는 덮어써서 안전해요'],
      ]}
      buttonLabel="백필 실행"
      disabled={!from || !to || from > to}
      run={() => backfillFlowScores(from, to)}
      renderResult={(text) => <BatchStartedResult text={text} />}
    >
      <TextField id="data-flow-from" label="시작일" type="date" value={from} onChange={setFrom} />
      <TextField id="data-flow-to" label="종료일" type="date" value={to} onChange={setTo} />
    </AdminJobPanel>
  )
}
