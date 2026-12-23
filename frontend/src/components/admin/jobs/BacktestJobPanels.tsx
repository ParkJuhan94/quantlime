import { useState } from 'react'
import { prepareBacktestDataset, runBacktest, runCrossSectionalBacktest, runUniverseBacktest } from '../../../api/admin'
import type { BacktestMarket } from '../../../types/admin'
import { AdminJobPanel, type JobPanelProps } from '../AdminJobPanel'
import { BatchStartedResult } from '../BatchStartedResult'
import { CheckField, SelectField, TextField } from './fields'

const MARKETS: BacktestMarket[] = ['KOSPI', 'KOSDAQ', 'NASDAQ', 'NYSE']

export function BacktestDatasetPanel(props: JobPanelProps) {
  return (
    <AdminJobPanel
      {...props}
      description="백테스트에 쓸 종목을 정하고 과거 가격과 벤치마크 지수를 한 번에 채웁니다."
      facts={[
        ['대상', '국내와 해외 거래대금 상위 500개'],
        ['지수', 'KOSPI, KOSDAQ, NASDAQ, S&P500'],
      ]}
      buttonLabel="데이터 준비"
      confirm={{
        title: '백테스트용 데이터를 준비할까요?',
        description: '유니버스 선정과 백필을 한 번에 돌려서 오래 걸리고 외부 시세 호출을 많이 써요.',
      }}
      run={prepareBacktestDataset}
      renderResult={(text) => <BatchStartedResult text={text} />}
    />
  )
}

export function BacktestStockPanel(props: JobPanelProps) {
  const [stockCode, setStockCode] = useState('')
  return (
    <AdminJobPanel
      {...props}
      description="종목 하나의 백테스트를 실행합니다. 국내(KOSPI, KOSDAQ)와 해외(NASDAQ, NYSE)를 지원해요."
      facts={[['진행', '끝날 때까지 이 화면에서 기다려요']]}
      buttonLabel="종목 실행"
      disabled={!stockCode.trim()}
      run={() => runBacktest(stockCode.trim())}
    >
      <TextField
        id="backtest-stock-code"
        label="종목 코드"
        value={stockCode}
        onChange={setStockCode}
        placeholder="005930"
      />
    </AdminJobPanel>
  )
}

export function BacktestUniversePanel(props: JobPanelProps) {
  const [force, setForce] = useState(false)
  return (
    <AdminJobPanel
      {...props}
      description="국내와 해외 상위 500개 종목 전체를 돌며 실행합니다. 오늘 이미 실행한 종목은 건너뛰어요."
      buttonLabel="전체 실행"
      confirm={{
        title: '유니버스 전체 백테스트를 실행할까요?',
        description: force
          ? '다시 실행 옵션이 켜져 있어 오늘 실행한 종목도 전부 다시 돌려요. 수십 분 이상 걸릴 수 있어요.'
          : '수십 분 이상 걸릴 수 있고, 오늘 이미 실행한 종목은 건너뛰어요.',
      }}
      run={() => runUniverseBacktest(force)}
      renderResult={(text) => <BatchStartedResult text={text} />}
    >
      <CheckField id="backtest-force" label="오늘 실행한 종목도 다시 실행" checked={force} onChange={setForce} />
    </AdminJobPanel>
  )
}

export function BacktestCrossPanel(props: JobPanelProps) {
  const [market, setMarket] = useState<BacktestMarket | ''>('')
  const [scoreVersion, setScoreVersion] = useState('v3.1')
  const [nullTest, setNullTest] = useState(false)
  const [nullRepeats, setNullRepeats] = useState(200)
  return (
    <AdminJobPanel
      {...props}
      description="같은 날짜의 여러 종목을 점수로 줄 세워 이후 수익률과 비교합니다(Rank IC)."
      facts={[['먼저 할 일', '유니버스 백테스트가 끝나 있어야 해요']]}
      buttonLabel="횡단면 실행"
      disabled={!scoreVersion.trim() || nullRepeats < 1}
      confirm={{
        title: '횡단면 백테스트를 실행할까요?',
        description: nullTest
          ? `순환이동 널 분포까지 ${nullRepeats}회 계산해서 훨씬 오래 걸려요.`
          : '저장된 결과를 줄 세워 계산해요. 시장을 비우면 4개 시장 전부 실행해요.',
      }}
      run={() =>
        runCrossSectionalBacktest({
          market: market || undefined,
          scoreVersion: scoreVersion.trim(),
          nullTest,
          nullRepeats,
        })
      }
      renderResult={(text) => <BatchStartedResult text={text} />}
    >
      <SelectField
        id="backtest-market"
        label="시장"
        value={market}
        onChange={(value) => setMarket(value as BacktestMarket | '')}
      >
        <option value="">전체(4개 시장)</option>
        {MARKETS.map((item) => (
          <option key={item} value={item}>
            {item}
          </option>
        ))}
      </SelectField>
      <TextField
        id="backtest-score-version"
        label="스코어 버전"
        value={scoreVersion}
        onChange={setScoreVersion}
        placeholder="v3.1"
      />
      <CheckField
        id="backtest-null-test"
        label="널 분포 검정 포함(오래 걸림)"
        checked={nullTest}
        onChange={setNullTest}
      />
      {nullTest && (
        <TextField
          id="backtest-null-repeats"
          label="널 분포 반복 횟수"
          type="number"
          min={1}
          value={String(nullRepeats)}
          onChange={(value) => setNullRepeats(Number(value))}
        />
      )}
    </AdminJobPanel>
  )
}
