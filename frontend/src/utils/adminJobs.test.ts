import { describe, expect, it } from 'vitest'
import type { BatchExecution } from '../types/admin'
import { ADMIN_JOBS, findConflict, lastRunText, recentRuns, runTone, todayInKorea } from './adminJobs'
import { jobLabel } from './batchExecution'

function execution(executionId: number, jobName: string, status: string, startTime: string | null): BatchExecution {
  return {
    executionId,
    jobInstanceId: executionId,
    jobName,
    status,
    exitCode: status,
    exitDescription: null,
    createTime: startTime,
    startTime,
    endTime: null,
    steps: [],
  }
}

describe('작업 목록', () => {
  it('작업 id가 겹치지 않는다', () => {
    expect(new Set(ADMIN_JOBS.map((job) => job.id)).size).toBe(ADMIN_JOBS.length)
  })

  it('배치 작업은 실행 이력에서 쓰는 이름이 모두 있다', () => {
    for (const job of ADMIN_JOBS) if ('jobName' in job) expect(jobLabel(job.jobName)).not.toBe(job.jobName)
  })
})

describe('findConflict', () => {
  const at = '2026-12-23T15:36:00'

  it('같은 묶음의 다른 배치가 돌고 있으면 그 실행을 돌려준다', () => {
    const running = execution(1, 'marketRefreshJob', 'STARTED', at)
    expect(findConflict('priceResettleJob', [running])).toBe(running)
    expect(findConflict('scoreRebuildJob', [running])).toBe(running)
  })

  it('화면에 없는 주간 백테스트도 백테스트 작업을 막는다', () => {
    expect(findConflict('backtestDatasetJob', [execution(1, 'backtestWeeklyJob', 'STARTED', at)])).not.toBeNull()
  })

  it('다른 묶음이거나 이미 끝난 실행은 막지 않는다', () => {
    const others = [execution(2, 'backtestWeeklyJob', 'STARTED', at), execution(1, 'marketRefreshJob', 'COMPLETED', at)]
    expect(findConflict('priceResettleJob', others)).toBeNull()
    expect(findConflict('flowScoreJob', others)).toBeNull()
  })

  it('묶음이 없는 작업은 자기 자신만 막는다', () => {
    expect(findConflict('flowScoreJob', [execution(1, 'flowScoreJob', 'STARTING', at)])).not.toBeNull()
  })
})

describe('지난 실행 표시', () => {
  it('해당 작업의 최근 실행만 정한 개수까지 고른다', () => {
    const list = [3, 2, 1].map((id) => execution(id, 'flowScoreJob', 'COMPLETED', null))
    const mixed = [execution(4, 'marketRefreshJob', 'COMPLETED', null), ...list]
    expect(recentRuns('flowScoreJob', mixed, 2).map((run) => run.executionId)).toEqual([3, 2])
  })

  it('오늘은 시각까지, 어제는 어제, 그 전은 날짜로 쓴다', () => {
    const text = (status: string, start: string | null) =>
      lastRunText(execution(1, 'flowScoreJob', status, start), '2026-12-23')
    expect(text('COMPLETED', '2026-12-23T18:37:02')).toBe('오늘 18:37 완료')
    expect(text('FAILED', '2026-12-22T17:02:00')).toBe('어제 실패')
    expect(text('STOPPED', '2026-12-10T17:02:00')).toBe('12-10 중단')
    expect(text('STARTED', '2026-12-23T18:37:02')).toBe('실행 중')
    expect(text('FAILED', null)).toBe('실패')
  })

  it('해가 바뀌어도 어제를 알아본다', () => {
    expect(lastRunText(execution(1, 'flowScoreJob', 'COMPLETED', '2026-12-31T18:37:02'), '2027-01-01')).toBe(
      '어제 완료',
    )
  })

  it('실패만 붉게, 중단은 주의로 구분한다', () => {
    expect(['COMPLETED', 'FAILED', 'STOPPED', 'STARTED'].map(runTone)).toEqual(['ok', 'bad', 'warn', 'run'])
  })

  it('오늘은 한국 날짜로 구한다', () => {
    expect(todayInKorea(new Date('2026-12-23T15:30:00Z'))).toBe('2026-12-24')
    expect(todayInKorea(new Date('2026-12-23T14:30:00Z'))).toBe('2026-12-23')
  })
})
