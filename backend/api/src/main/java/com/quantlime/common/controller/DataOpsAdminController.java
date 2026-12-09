package com.quantlime.common.controller;

import com.quantlime.batch.common.BatchExecutionView;
import com.quantlime.batch.common.BatchJobLaunchService;
import com.quantlime.batch.common.BatchLaunchRejectedException;
import com.quantlime.batch.price.PriceResettleMarket;
import com.quantlime.market.service.MarketDataRefreshService;
import com.quantlime.price.dto.PriceJumpReport;
import com.quantlime.price.service.DailyPriceIntegrityService;
import com.quantlime.price.service.RegularCloseBackfillService;
import com.quantlime.stock.dto.StockMasterSyncResult;
import com.quantlime.stock.service.DomesticStockMasterSyncService;
import com.quantlime.stock.service.OverseasStockMasterSyncService;
import com.quantlime.tradingflow.service.StockInvestorTradingRefreshService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 운영에서 시세·스코어 데이터가 어긋났을 때 수동으로 바로잡는 트리거. ROLE_ADMIN만 호출 가능(SecurityConfig의
 * /api/admin/** 매처 참고). DevController(/dev/**)는 @Profile("dev")라 prod 백엔드에 존재하지 않아, 같은 서비스 빈을
 * 재사용해 운영용으로 노출한다(BacktestAdminController와 동일 패턴). 로컬 스크립트와 문서가 /dev 경로를 쓰고 있어
 * DevController 쪽은 그대로 둔다.
 */
@Tag(name = "데이터 운영 관리자 API")
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/data")
public class DataOpsAdminController {

    // 종목 코드는 쉼표로 이어 Job 파라미터(문자열 2500자 제한) 하나에 담는다 - 6자리 코드 200개면 약 1,400자다
    private static final int MAX_BACKFILL_STOCK_CODES = 200;

    private final DomesticStockMasterSyncService domesticStockMasterSyncService;
    private final OverseasStockMasterSyncService overseasStockMasterSyncService;
    private final MarketDataRefreshService marketDataRefreshService;
    private final DailyPriceIntegrityService dailyPriceIntegrityService;
    private final BatchJobLaunchService batchJobLaunchService;
    private final StockInvestorTradingRefreshService stockInvestorTradingRefreshService;

    @PostMapping("/stock-master/sync")
    @Operation(summary = "국내 종목마스터 동기화", description = "신규상장·상장폐지를 반영한다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> syncDomesticStockMaster() {
        log.info("[admin] 국내 종목마스터 동기화 수동 트리거 시작");
        StockMasterSyncResult result = domesticStockMasterSyncService.syncStockMaster();
        log.info("[admin] 국내 종목마스터 동기화 수동 트리거 완료: 신규상장={}건, 상장폐지={}건",
            result.newlyListedCount(), result.delistedCount());
        return ResponseEntity.ok("종목마스터 동기화 완료: 신규상장 %d건, 상장폐지 %d건"
            .formatted(result.newlyListedCount(), result.delistedCount()));
    }

    @PostMapping("/stock-master/overseas/sync")
    @Operation(summary = "해외 종목마스터(NASDAQ/NYSE) 동기화")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> syncOverseasStockMaster() {
        log.info("[admin] 해외 종목마스터 동기화 수동 트리거 시작");
        overseasStockMasterSyncService.syncAll();
        log.info("[admin] 해외 종목마스터 동기화 수동 트리거 완료");
        return ResponseEntity.ok("해외 종목마스터 동기화 완료");
    }

    @PostMapping("/refresh")
    @Operation(summary = "가격+스코어 갭필",
        description = "전 상장종목(국내+해외)의 마지막 저장일 다음날부터 오늘까지를 채운다. stockCode를 주면 그 종목만 동기로 처리한다. "
            + "전종목은 Spring Batch Job(marketRefreshJob)을 시작하고 202와 executionId를 바로 돌려준다(1시간 이상 걸림). "
            + "진행은 GET /batch/executions/{id}로 보고, fan-in 대기 시간 초과로 FAILED가 되면 POST /batch/executions/{id}/restart로 "
            + "다시 돌린다(이미 최신인 종목은 건너뛴다). 스케줄러나 기동 캐치업이 이미 실행 중이면 409.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> refresh(@RequestParam(required = false) String stockCode) {
        if (stockCode != null) {
            log.info("[admin] 가격/스코어 갱신 수동 트리거 시작(단건): stockCode={}", stockCode);
            marketDataRefreshService.refreshStock(stockCode);
            log.info("[admin] 가격/스코어 갱신 수동 트리거 완료(단건): stockCode={}", stockCode);
            return ResponseEntity.ok("가격/스코어 갱신 완료: " + stockCode);
        }
        log.info("[admin] 가격/스코어 갱신 배치 시작 요청(전종목)");
        try {
            long executionId = batchJobLaunchService.launchMarketRefresh();
            return ResponseEntity.accepted().body("전종목 가격/스코어 갱신 시작: executionId=%d".formatted(executionId));
        } catch (BatchLaunchRejectedException e) {
            // 거부 사유는 로그로만 남기고 응답에는 고정 문구를 쓴다(flow-scores/backfill과 같은 이유)
            log.warn("[admin] 가격/스코어 갱신 시작 거부: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT)
                .body("이미 실행 중인 갱신이 있거나 배치를 시작할 수 없습니다. 배치 실행 이력과 서버 로그를 확인하세요.");
        }
    }

    @PostMapping("/prices/resettle")
    @Operation(summary = "가격 재확정 일괄 복구(비동기 배치)",
        description = "market(DOMESTIC/OVERSEAS/ALL)의 전 상장종목에 대해 from~오늘 구간을 무조건 재조회해 덮어쓰는 Spring Batch Job"
            + "(priceResettleJob)을 시작하고 202와 executionId를 바로 돌려준다(25분 이상). 국내를 포함하면 재확정이 풀어 둔 정규장 종가를 "
            + "같은 Job 안에서 곧바로 다시 확정하니 정규장 종가 소급 확정을 따로 실행하지 않아도 된다. 진행은 GET /batch/executions/{id}, "
            + "중간에 실패하면 POST /batch/executions/{id}/restart로 끊긴 종목부터 이어 간다. 외부 API 실패는 종목당 2회 시도한 뒤 "
            + "그 종목만 건너뛰고(상한 50), 시세 서킷이 열리면 FAILED가 된다. market이 enum 값이 아니면 400, "
            + "가격·스코어 Job이 이미 실행 중이면 409.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> resettlePrices(
            @RequestParam PriceResettleMarket market,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from) {
        log.info("[admin] 가격 재확정 배치 시작 요청: market={}, from={}", market, from);
        try {
            long executionId = batchJobLaunchService.launchPriceResettle(market, from);
            return ResponseEntity.accepted()
                .body("가격 재확정 시작: market=%s, from=%s, executionId=%d".formatted(market, from, executionId));
        } catch (BatchLaunchRejectedException e) {
            // 거부 사유(실행 중·메타 테이블 누락)는 로그로만 남기고 응답에는 고정 문구를 쓴다 - 예외 메시지를 응답에 노출하지 않는다
            log.warn("[admin] 가격 재확정 시작 거부: {}", e.getMessage());
            return conflict();
        }
    }

    @PostMapping("/prices/repair-adjusted")
    @Operation(summary = "수정주가 소급 재조정(액면분할/병합) 복구",
        description = "from~오늘 구간에서 가격제한폭을 넘는 종가 점프를 스캔하고, dryRun=false면 걸린 종목만 전 구간 재백필한다. "
            + "dryRun=true(기본값)면 외부 API 호출 없이 스캔 결과만 반환하니 먼저 그걸로 확인할 것.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<PriceJumpReport>> repairAdjustedPrices(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(defaultValue = "true") boolean dryRun) {
        log.info("[admin] 수정주가 재조정 복구 수동 트리거 시작: from={}, dryRun={}", from, dryRun);
        List<PriceJumpReport> jumps = dailyPriceIntegrityService.repairDomesticAdjusted(from, dryRun);
        log.info("[admin] 수정주가 재조정 복구 수동 트리거 완료: 발견={}건, dryRun={}", jumps.size(), dryRun);
        return ResponseEntity.ok(jumps);
    }

    @PostMapping("/prices/backfill-regular-close")
    @Operation(summary = "정규장 종가 소급 확정(비동기 배치)",
        description = "close_price를 정규장 종가로 전환(2026-09-21)하기 전에 저장됐거나 재확정·수정주가 복구가 확정을 푼 국내 일봉 행을 "
            + "1분봉 API로 소급 확정하는 Spring Batch Job(regularCloseBackfillJob)을 시작하고 202와 executionId를 바로 돌려준다. "
            + "stockCodes 생략 시 국내 전종목(약 1.5시간), days 생략 시 재확정 윈도우(20일)이며 구간은 시작 시각 기준으로 고정된다. "
            + "이미 확정된 행은 건너뛰어 멱등이다. 종목 단위로 진행하며 확정·건너뜀·실패 건수는 실행 상세의 종료 설명에 남는다. "
            + "중간에 실패하면 POST /batch/executions/{id}/restart로 끊긴 종목부터 이어 가고, 새로 시작하면 처음부터 훑되 확정된 행은 "
            + "건너뛴다. 서버 기동 직후엔 캐치업이 새 행을 만들어 미확정 행이 남을 수 있으니 캐치업이 끝난 뒤 한 번 더 호출할 것. "
            + "stockCodes는 200개까지, days는 1 이상. 가격·스코어 Job이 이미 실행 중이면 409.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> backfillRegularClose(
            @RequestParam(required = false) List<String> stockCodes,
            @RequestParam(required = false) Integer days) {
        if (days != null && days < 1) {
            return ResponseEntity.badRequest().body("days는 1 이상이어야 합니다.");
        }
        if (stockCodes != null && stockCodes.size() > MAX_BACKFILL_STOCK_CODES) {
            return ResponseEntity.badRequest()
                .body("stockCodes는 %d개까지 지정할 수 있습니다. 전종목은 비워 두세요.".formatted(MAX_BACKFILL_STOCK_CODES));
        }
        int windowDays = days != null ? days : RegularCloseBackfillService.DEFAULT_BACKFILL_DAYS;
        log.info("[admin] 정규장 종가 소급 확정 배치 시작 요청: 종목수={}, days={}",
            stockCodes == null ? "전체" : stockCodes.size(), windowDays);
        try {
            long executionId = batchJobLaunchService.launchRegularCloseBackfill(stockCodes, windowDays);
            return ResponseEntity.accepted().body("정규장 종가 소급 확정 시작: executionId=%d".formatted(executionId));
        } catch (BatchLaunchRejectedException e) {
            log.warn("[admin] 정규장 종가 소급 확정 시작 거부: {}", e.getMessage());
            return conflict();
        }
    }

    @PostMapping("/stock-investor-trading/refresh")
    @Operation(summary = "종목별 투자자 매매동향 최근 구간 갱신(비동기)",
        description = "국내 전 종목의 최근 20거래일을 토스에서 다시 받아 신규는 저장하고 바뀐 행(잠정→확정)은 덮어쓴다. "
            + "약 7분 걸리는 작업이라 시작만 하고 202를 바로 돌려주며 진행은 서버 로그로 본다. 이미 실행 중이면 409.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> refreshStockInvestorTrading() {
        log.info("[admin] 종목별 투자자 매매동향 갱신 시작 요청");
        if (!stockInvestorTradingRefreshService.startRefreshAsync()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("이미 종목별 투자자 매매동향 작업이 실행 중입니다.");
        }
        return ResponseEntity.accepted().body("종목별 투자자 매매동향 갱신을 시작했습니다. 진행은 서버 로그로 확인하세요.");
    }

    @PostMapping("/stock-investor-trading/backfill")
    @Operation(summary = "종목별 투자자 매매동향 과거 이력 백필(비동기)",
        description = "국내 전 종목의 과거 이력을 days건(거래일 기록 수, 기본 400, 1~1000)까지 100건씩 받아 저장한다. "
            + "400건이면 종목당 4회 호출로 전종목 약 26분이 걸려 시작만 하고 202를 바로 돌려준다. "
            + "이미 저장된 행은 updatedAt이 같으면 건너뛰어 멱등이라 중간에 끊겨도 다시 호출하면 된다. 이미 실행 중이면 409.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> backfillStockInvestorTrading(@RequestParam(defaultValue = "400") int days) {
        if (days < 1 || days > 1000) {
            return ResponseEntity.badRequest().body("days는 1~1000이어야 합니다.");
        }
        log.info("[admin] 종목별 투자자 매매동향 백필 시작 요청: days={}", days);
        if (!stockInvestorTradingRefreshService.startBackfillAsync(days)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body("이미 종목별 투자자 매매동향 작업이 실행 중입니다.");
        }
        return ResponseEntity.accepted().body("종목별 투자자 매매동향 백필을 시작했습니다: days=" + days + ". 진행은 서버 로그로 확인하세요.");
    }

    @PostMapping("/scores/rebuild")
    @Operation(summary = "스코어 재구성(파괴적, 비동기 배치)",
        description = "from 이후 스코어를 전부 지우고 전 상장종목을 다시 계산하는 Spring Batch Job을 시작하고 executionId를 바로 돌려준다. "
            + "진행 상황은 GET /batch/executions/{id}로 본다. 계산이 중간에 실패하면 FAILED로 남고 "
            + "POST /batch/executions/{id}/restart로 삭제는 건너뛰고 끊긴 청크부터 이어서 계산한다. "
            + "지우는 작업이므로 confirm=true를 명시해야 실행된다. 이미 실행 중이면 409. "
            + "정규화는 하지 않으니 끝난 뒤 /refresh가 필요하다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> rebuildScores(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(defaultValue = "false") boolean confirm) {
        if (!confirm) {
            return ResponseEntity.badRequest()
                .body("from 이후 스코어를 전부 지우고 다시 계산합니다. 실행하려면 confirm=true를 지정하세요.");
        }
        log.info("[admin] 스코어 재구성 배치 시작 요청: from={}", from);
        try {
            long executionId = batchJobLaunchService.launchScoreRebuild(from);
            return ResponseEntity.accepted().body("스코어 재구성 시작: from=%s, executionId=%d".formatted(from, executionId));
        } catch (BatchLaunchRejectedException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
        }
    }

    @PostMapping("/flow-scores/backfill")
    @Operation(summary = "수급 점수 백필(비동기 배치)",
        description = "from~to 거래일의 종목별 수급 점수를 계산해 저장하는 Spring Batch Job을 시작하고 executionId를 바로 돌려준다. "
            + "이미 있는 날짜는 덮어쓰니(upsert) 다시 실행해도 안전하다. 매일 18:30 수급 갱신이 끝나면 그날치는 자동으로 계산되므로, "
            + "이 트리거는 과거 이력을 채우거나 수급 재수집 뒤 구간을 다시 계산할 때 쓴다. 점수 하나에 약 120거래일의 앞선 "
            + "수급·일봉이 필요하니 수급 이력(/stock-investor-trading/backfill)이 먼저 채워져 있어야 한다. 진행은 "
            + "GET /batch/executions/{id}, 실패 시 POST /batch/executions/{id}/restart로 끊긴 청크부터 이어서 한다. "
            + "이미 실행 중이면 409, from이 to보다 늦으면 400.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> backfillFlowScores(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (from.isAfter(to)) {
            return ResponseEntity.badRequest().body("from은 to보다 늦을 수 없습니다.");
        }
        log.info("[admin] 수급 점수 백필 배치 시작 요청: from={}, to={}", from, to);
        try {
            long executionId = batchJobLaunchService.launchFlowScore(from, to);
            return ResponseEntity.accepted()
                .body("수급 점수 백필 시작: executionId=%d".formatted(executionId));
        } catch (BatchLaunchRejectedException e) {
            // 거부 사유(실행 중·메타 테이블 누락)는 로그로만 남기고 응답에는 고정 문구를 쓴다 - 예외 메시지를 응답에 노출하지 않는다
            log.warn("[admin] 수급 점수 백필 시작 거부: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT)
                .body("이미 실행 중인 배치가 있거나 배치를 시작할 수 없습니다. 배치 실행 이력과 서버 로그를 확인하세요.");
        }
    }

    @GetMapping("/batch/executions")
    @Operation(summary = "최근 배치 실행 목록",
        description = "모든 Job의 최근 실행을 만든 시각 내림차순으로 돌려준다(Step 없는 요약, limit 1~50, 기본 20). "
            + "Step별 상세는 GET /batch/executions/{id}.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<BatchExecutionView>> getRecentBatchExecutions(
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(batchJobLaunchService.recentExecutions(limit));
    }

    @GetMapping("/batch/executions/{executionId}")
    @Operation(summary = "배치 실행 상태 조회", description = "Job 상태와 Step별 읽기/쓰기/skip 수를 돌려준다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<BatchExecutionView> getBatchExecution(@PathVariable long executionId) {
        return ResponseEntity.ok(batchJobLaunchService.getExecution(executionId));
    }

    @PostMapping("/batch/executions/{executionId}/restart")
    @Operation(summary = "실패한 배치 재시작",
        description = "FAILED/STOPPED 실행을 같은 파라미터로 다시 시작한다. 완료된 Step(삭제 단계 포함)은 건너뛰고 끊긴 청크부터 이어 간다.")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<String> restartBatchExecution(@PathVariable long executionId) {
        log.info("[admin] 배치 재시작 요청: executionId={}", executionId);
        try {
            long newExecutionId = batchJobLaunchService.restart(executionId);
            return ResponseEntity.accepted().body("배치 재시작: executionId=" + newExecutionId);
        } catch (BatchLaunchRejectedException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
        }
    }

    private static ResponseEntity<String> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body("이미 실행 중인 배치가 있거나 배치를 시작할 수 없습니다. 배치 실행 이력과 서버 로그를 확인하세요.");
    }
}
