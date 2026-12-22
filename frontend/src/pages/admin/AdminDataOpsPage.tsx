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
} from '../../api/admin'
import { AdminActionCard } from '../../components/admin/AdminActionCard'
import { BatchStartedResult } from '../../components/admin/BatchStartedResult'
import type { PriceRepairMarket } from '../../types/admin'
import { INVESTOR_TRADING_BACKFILL, parseBackfillDays } from '../../utils/adminInvestorTrading'

const INPUT_CLASS =
  'w-full rounded-lg border border-gray-200 px-3 py-2 text-sm text-gray-900 outline-none focus:border-gray-900'

const MARKET_OPTIONS: { value: PriceRepairMarket; label: string }[] = [
  { value: 'all', label: '국내와 해외 모두' },
  { value: 'domestic', label: '국내만' },
  { value: 'overseas', label: '해외만' },
]

function splitCodes(raw: string): string[] {
  return raw
    .split(/[\s,]+/)
    .map((code) => code.trim())
    .filter(Boolean)
}

export function AdminDataOpsPage() {
  const [refreshCode, setRefreshCode] = useState('')
  const [resettleMarket, setResettleMarket] = useState<PriceRepairMarket>('all')
  const [resettleFrom, setResettleFrom] = useState('')
  const [repairFrom, setRepairFrom] = useState('')
  const [dryRun, setDryRun] = useState(true)
  const [backfillCodes, setBackfillCodes] = useState('')
  const [backfillDays, setBackfillDays] = useState('')
  const [rebuildFrom, setRebuildFrom] = useState('')
  const [tradingDays, setTradingDays] = useState('')
  const [flowFrom, setFlowFrom] = useState('')
  const [flowTo, setFlowTo] = useState('')

  const days = backfillDays.trim() === '' ? undefined : Number(backfillDays)
  const backfillTargets = splitCodes(backfillCodes)
  const parsedTradingDays = parseBackfillDays(tradingDays)

  return (
    <div className="flex flex-col gap-4">
      <div>
        <h2 className="text-base font-bold text-gray-900">데이터 복구</h2>
        <p className="text-sm text-gray-500">
          시세와 스코어가 어긋났을 때 운영에서 직접 바로잡는 도구예요. 배치로 도는 작업은 화면을 닫아도 계속되고 진행은
          배치 실행 이력에서 봅니다. 그 밖의 오래 걸리는 작업은 응답이 끊겨도 서버에서는 계속 진행되니 서버 로그로
          확인하세요.
        </p>
      </div>

      <AdminActionCard
        title="1. 국내 종목 마스터 동기화"
        description="신규 상장과 상장 폐지를 반영합니다."
        buttonLabel="국내 동기화"
        run={syncDomesticStockMaster}
      />

      <AdminActionCard
        title="2. 해외 종목 마스터 동기화"
        description="NASDAQ과 NYSE 종목을 동기화합니다."
        buttonLabel="해외 동기화"
        run={syncOverseasStockMaster}
      />

      <AdminActionCard
        title="3. 가격과 스코어 채우기"
        description="마지막 저장일 다음 날부터 오늘까지 비어 있는 가격과 스코어를 채웁니다. 종목 코드를 비우면 전종목 배치를 시작하고 진행은 배치 실행 이력에서 봅니다. 이미 다른 갱신이 돌고 있으면 시작하지 않습니다."
        buttonLabel="채우기 실행"
        confirm={
          refreshCode.trim()
            ? undefined
            : {
                title: '전종목을 채울까요?',
                description:
                  '국내와 해외 약 9천 종목이라 1시간 넘게 걸리고 외부 시세 호출을 많이 써요. 배치로 돌아서 화면을 닫아도 계속됩니다.',
              }
        }
        run={() => refreshPricesAndScores(refreshCode.trim() || undefined)}
        renderResult={(text) => <BatchStartedResult text={text} />}
      >
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-refresh-code">
          종목 코드(선택)
          <input
            id="data-refresh-code"
            value={refreshCode}
            onChange={(event) => setRefreshCode(event.target.value)}
            placeholder="비우면 전종목"
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
      </AdminActionCard>

      <AdminActionCard
        title="4. 가격 재확정"
        description="선택한 시작일부터 오늘까지 전 상장 종목의 가격을 다시 조회해 덮어씁니다. 장중 값이 그대로 굳은 기존 오염을 고칠 때 써요. 배치로 돌아가며, 국내 종목은 재확정이 풀어 둔 정규장 종가를 같은 작업 안에서 다시 확정하니 6번을 따로 실행하지 않아도 됩니다. 도는 동안 15:36 정기 갱신은 시작되지 않고 끝난 뒤 이어서 실행돼요. 다른 가격·스코어 배치가 돌고 있으면 시작하지 않습니다."
        buttonLabel="재확정 실행"
        disabled={!resettleFrom}
        confirm={{
          title: '가격을 다시 조회해 덮어쓸까요?',
          description: `${resettleFrom}부터 오늘까지 전 상장 종목을 다시 조회해요. 25분 넘게 걸리고 외부 시세 호출을 많이 써요. 배치로 돌아서 화면을 닫아도 계속됩니다.`,
        }}
        run={() => resettlePrices(resettleMarket, resettleFrom)}
        renderResult={(text) => <BatchStartedResult text={text} />}
      >
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-resettle-market">
          시장
          <select
            id="data-resettle-market"
            value={resettleMarket}
            onChange={(event) => setResettleMarket(event.target.value as PriceRepairMarket)}
            className={`mt-1 ${INPUT_CLASS}`}
          >
            {MARKET_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        </label>
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-resettle-from">
          시작일
          <input
            id="data-resettle-from"
            type="date"
            value={resettleFrom}
            onChange={(event) => setResettleFrom(event.target.value)}
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
      </AdminActionCard>

      <AdminActionCard
        title="5. 수정주가 점검과 복구"
        description="액면 분할이나 병합으로 종가가 가격제한폭을 넘어 튄 종목을 찾습니다. 점검만 하는 모드가 기본이고, 끄면 걸린 종목을 전 구간 다시 채웁니다."
        buttonLabel={dryRun ? '점검 실행' : '복구 실행'}
        disabled={!repairFrom}
        tone={dryRun ? 'default' : 'danger'}
        confirm={
          dryRun
            ? undefined
            : {
                title: '걸린 종목을 전 구간 다시 채울까요?',
                description:
                  '점검 모드를 껐어요. 가격 제한폭을 넘은 종목의 과거 가격을 전부 다시 받아 덮어써요. 그 종목들은 정규장 종가 확정이 전 구간 풀리니, 끝나면 결과의 종목 코드로 6번을 다시 실행하세요.',
              }
        }
        run={() => repairAdjustedPrices(repairFrom, dryRun)}
        renderResult={(jumps) =>
          jumps.length === 0 ? (
            <p>튄 종목이 없어요.</p>
          ) : (
            <ul className="flex flex-col gap-1">
              <li className="text-xs text-gray-400">{jumps.length}건 발견</li>
              {!dryRun && (
                <li className="font-semibold text-gray-900">
                  다음 단계: 아래 종목 코드로 6번 정규장 종가 소급 확정을 실행하세요.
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
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-repair-from">
          시작일
          <input
            id="data-repair-from"
            type="date"
            value={repairFrom}
            onChange={(event) => setRepairFrom(event.target.value)}
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
        <label htmlFor="data-repair-dry-run" className="flex items-center gap-2 text-sm text-gray-700">
          <input
            id="data-repair-dry-run"
            type="checkbox"
            checked={dryRun}
            onChange={(event) => setDryRun(event.target.checked)}
          />
          점검만 하기(복구하지 않음)
        </label>
      </AdminActionCard>

      <AdminActionCard
        title="6. 정규장 종가 소급 확정"
        description="종가를 정규장 마감가로 바꾸기 전에 저장된 행을 1분봉으로 다시 확정합니다. 배치로 돌아가며, 중간에 끊기면 배치 실행 이력에서 끊긴 종목부터 이어서 실행할 수 있어요. 새로 실행하면 처음부터 훑지만 이미 확정된 행은 건너뛰니 다시 실행해도 안전합니다. 전종목은 약 1.5시간이 걸리니 먼저 종목 몇 개로 확인하세요. 도는 동안 15:36 정기 갱신은 시작되지 않고 끝난 뒤 이어서 실행돼요."
        buttonLabel="소급 확정"
        disabled={days !== undefined && (!Number.isInteger(days) || days < 1)}
        confirm={
          backfillTargets.length > 0
            ? undefined
            : {
                title: '국내 전종목을 소급 확정할까요?',
                description:
                  '약 1.5시간이 걸려요. 배치로 돌아서 화면을 닫아도 계속됩니다. 서버를 막 켠 직후라면 따라잡기 작업이 끝난 뒤에 실행하고, 끝나면 한 번 더 실행하세요.',
              }
        }
        run={() => backfillRegularClose(backfillTargets, days)}
        renderResult={(text) => <BatchStartedResult text={text} />}
      >
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-backfill-codes">
          종목 코드(선택, 쉼표나 공백으로 구분)
          <input
            id="data-backfill-codes"
            value={backfillCodes}
            onChange={(event) => setBackfillCodes(event.target.value)}
            placeholder="비우면 국내 전종목"
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-backfill-days">
          최근 며칠(선택)
          <input
            id="data-backfill-days"
            type="number"
            min={1}
            value={backfillDays}
            onChange={(event) => setBackfillDays(event.target.value)}
            placeholder="비우면 20일"
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
      </AdminActionCard>

      <AdminActionCard
        title="7. 스코어 재구성"
        description="전 상장 종목을 다시 계산해 선택한 날짜 이후의 스코어를 덮어씁니다. 도는 동안에도 기존 점수가 계속 보입니다. 재구성 중에는 전종목 갱신(15:36 정기 실행 포함)이 시작되지 않고, 재구성이 끝나면 3번(가격과 스코어 채우기)과 같은 갱신이 자동으로 이어서 실행돼 그날 가격과 순위 정규화가 반영됩니다."
        buttonLabel="재구성 실행"
        tone="danger"
        disabled={!rebuildFrom}
        confirm={{
          title: '스코어를 다시 계산해 덮어쓸까요?',
          description: `${rebuildFrom} 이후 스코어를 새 값으로 바꿔요. 이전 값으로 되돌릴 수 없어요. 계산이 중간에 실패하면 이전 값과 새 값이 섞여 있게 되지만, 배치 실행 화면에서 이어서 실행할 수 있어요.`,
        }}
        run={() => rebuildScores(rebuildFrom)}
        renderResult={(text) => <BatchStartedResult text={text} />}
      >
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-rebuild-from">
          시작일
          <input
            id="data-rebuild-from"
            type="date"
            value={rebuildFrom}
            onChange={(event) => setRebuildFrom(event.target.value)}
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
      </AdminActionCard>

      <AdminActionCard
        title="8. 수급 이력 갱신"
        description="국내 전 종목의 종목별 투자자 매매동향 최근 20거래일을 다시 받아 신규는 저장하고 잠정에서 확정으로 바뀐 행은 덮어씁니다. 약 7분이 걸려요. 배치가 아니라 서버 안에서 비동기로 돌아서 시작 응답에 실행 번호가 없고 진행은 서버 로그로 확인합니다. 이미 수급 작업이 돌고 있으면 시작하지 않습니다."
        buttonLabel="갱신 실행"
        run={refreshInvestorTrading}
      />

      <AdminActionCard
        title="9. 수급 이력 백필"
        description="국내 전 종목의 과거 수급 이력을 입력한 거래일 수만큼(최대 1000) 받아 저장합니다. 이미 저장된 행은 건너뛰어 다시 실행해도 안전해요. 수급 점수(10번)를 과거로 채우기 전에 먼저 끝내 두세요. 비배치 작업이라 진행은 서버 로그로 확인하고, 이미 수급 작업이 돌고 있으면 시작하지 않습니다."
        buttonLabel="백필 실행"
        disabled={parsedTradingDays === null}
        confirm={{
          title: '수급 이력을 과거까지 받을까요?',
          description: `국내 전 종목을 ${parsedTradingDays ?? INVESTOR_TRADING_BACKFILL.default}거래일치까지 받아요. 400건 기준 약 26분이 걸리고 외부 시세 호출을 많이 써요. 화면을 닫아도 서버에서는 계속 진행돼요.`,
        }}
        run={() => backfillInvestorTrading(parsedTradingDays ?? undefined)}
      >
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-trading-days">
          거래일 수(선택, 1~1000)
          <input
            id="data-trading-days"
            type="number"
            min={INVESTOR_TRADING_BACKFILL.min}
            max={INVESTOR_TRADING_BACKFILL.max}
            value={tradingDays}
            onChange={(event) => setTradingDays(event.target.value)}
            placeholder={`비우면 ${INVESTOR_TRADING_BACKFILL.default}일`}
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
      </AdminActionCard>

      <AdminActionCard
        title="10. 수급 점수 백필"
        description="선택한 기간의 종목별 수급 점수를 계산해 저장합니다. 이미 있는 날짜는 덮어쓰니 다시 실행해도 안전해요. 매일 저녁 수급 갱신이 끝나면 그날치는 자동으로 계산되고, 이 작업은 과거 이력을 채우거나 수급을 다시 수집한 뒤 구간을 다시 계산할 때 써요. 점수 하나에 약 120거래일의 앞선 수급이 필요하니 종목별 수급 이력(8·9번)이 먼저 채워져 있어야 합니다."
        buttonLabel="백필 실행"
        disabled={!flowFrom || !flowTo || flowFrom > flowTo}
        run={() => backfillFlowScores(flowFrom, flowTo)}
        renderResult={(text) => <BatchStartedResult text={text} />}
      >
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-flow-from">
          시작일
          <input
            id="data-flow-from"
            type="date"
            value={flowFrom}
            onChange={(event) => setFlowFrom(event.target.value)}
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
        <label className="block text-sm font-semibold text-gray-700" htmlFor="data-flow-to">
          종료일
          <input
            id="data-flow-to"
            type="date"
            value={flowTo}
            onChange={(event) => setFlowTo(event.target.value)}
            className={`mt-1 ${INPUT_CLASS}`}
          />
        </label>
      </AdminActionCard>
    </div>
  )
}
