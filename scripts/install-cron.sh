#!/usr/bin/env bash
# EC2에서 최초 1회(또는 스크립트 경로가 바뀔 때) 실행 - MySQL/업로드 백업을
# crontab에 등록한다. 의도한 실행 시각은 KST 기준 20시 10분/20시 15분(장중과
# 서버 중지 구간 20:30~07:40(주말은 금 20:30~월 07:40)을 피한 시간대, 2026-10-22 새벽 3시에서 이동, 2026-12-22 중지 시각이 20:30으로 당겨져 다시 앞당김)이지만, EC2 호스트 자체가 UTC(Etc/UTC)로
# 떠 있어 시각은 UTC로 환산해 적는다 - crontab 시각은 항상 호스트
# 로컬시간 기준이기 때문(cron(8)). KST가 UTC+9라 "매일 03:00/03:15 KST"는
# "전날 18:00/18:15 UTC"와 같다 - 매일 도는 배치라 날짜가 하루 당겨지는 것
# 자체는 문제가 안 된다(2026-09-10 발견 - 최초 등록 이후 KST 시각을 그대로
# 적어놔서 실제로는 03:00/03:15 UTC = 정오 무렵 KST, 즉 장중에 돌고 있었다.
# `date`/`timedatectl`로 호스트 타임존 확인 없이 KST 습관대로 적은 게
# 원인 - docs/00-sre/SRE.md "백업" 절 참고).
#
# 헬스/리소스 지표는 더 이상 여기서 다루지 않는다 - CloudWatch 커스텀
# 메트릭 대신 PLG 관측성 스택(docker-compose.monitoring.yml,
# node-exporter/cAdvisor + Prometheus + Alertmanager)으로 일원화했다
# (docs/DEPLOYMENT.md 참고). 컨테이너별 지표만은 예외다 - cAdvisor가 Docker 29에서
# 컨테이너를 못 읽어(2026-10-03 확인) 제거하고, report-container-metrics.sh가
# 그 자리를 1분 주기로 대신한다(FrontendDown/RedpandaDown/ContainerRestartLoop 알림의 입력).
#
# 부팅 시 자동 기동(@reboot): 컨테이너 restart 정책이 on-failure:5라 EC2를
# stop/start하거나 재부팅하면(도커 데몬이 컨테이너를 정상 정지시켜 "수동
# 정지"로 기록됨) 스택이 자동으로 올라오지 않는다(2026-10-01 실측 - 부팅
# 후 컨테이너 전부 Exited). unless-stopped로 바꾸면 compose의
# depends_on(service_healthy) 순서가 무시돼 4GB 인스턴스에서 MySQL/JVM/
# Redpanda가 동시에 뜨고 크래시 루프 상한도 사라지므로, 정책은 그대로
# 두고 부팅 시 `compose up -d`를 한 번 실행해 순서를 보장한다.
#
# 멱등성: 마커 주석(quantlime-backup-mysql 등)으로 기존에 등록된 줄을 찾아
# 항상 이 스크립트가 정의한 최신 내용으로 덮어쓴다 - "마커가 있으면
# 건너뛴다"였던 이전 방식은 시각/경로가 바뀌어도 재실행 시 갱신되지 않는
# 별개 버그였다(위 UTC 전환이 실제로 그 버그에 걸려 발견됨). 매번
# 지우고-다시-쓰는 방식이라 여러 번 실행해도 중복 등록되지 않는다.
set -euo pipefail

QUANTLIME_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOG_DIR="$QUANTLIME_DIR/logs"
mkdir -p "$LOG_DIR"

BACKUP_MARKER="# quantlime-backup-mysql"
UPLOADS_MARKER="# quantlime-backup-uploads"
BOOT_MARKER="# quantlime-boot-up"
METRICS_MARKER="# quantlime-container-metrics"

# 11:10/11:15 UTC = 20:10/20:15 KST(같은 날) - 운영 EC2가 20:30 KST에 중지(주말은 금 20:30~월 07:40)되므로
# 새벽 시각은 영영 못 돈다(크론은 놓친 실행을 따라잡지 않는다). 당일 일배치(15:36)와
# 19:45 구독 갱신·19:55 알림 정리·20:05 텔레그램 다이제스트가 끝난 뒤라 그날 데이터가 백업에 담긴다.
# 중지 시각(EventBridge)을 바꾸면 이 두 줄과 저녁 @Scheduled 작업 시각도 함께 확인할 것 - 2026-12-21에
# 중지만 20:30으로 당겨져 21:30 백업이 실행되지 않았다.
BACKUP_LINE="10 11 * * * $QUANTLIME_DIR/scripts/backup-mysql.sh >> $LOG_DIR/backup-mysql.log 2>&1 $BACKUP_MARKER"
UPLOADS_LINE="15 11 * * * $QUANTLIME_DIR/scripts/backup-uploads.sh >> $LOG_DIR/backup-uploads.log 2>&1 $UPLOADS_MARKER"
# 1분마다(UTC/KST 무관) - docker stats 결과를 textfile collector로 내보낸다.
METRICS_LINE="* * * * * $QUANTLIME_DIR/scripts/report-container-metrics.sh >> $LOG_DIR/report-container-metrics.log 2>&1 $METRICS_MARKER"

# 크론 @reboot 시점엔 도커 데몬이 아직 준비 전일 수 있어 최대 5분 대기 후 기동.
# 이미지는 pull하지 않는다(배포는 CD 몫, 부팅 복구는 기존 이미지로 충분).
BOOT_LINE="@reboot for i in \$(seq 60); do docker info >/dev/null 2>&1 && break; sleep 5; done; cd $QUANTLIME_DIR && docker compose -f docker-compose.prod.yml -f docker-compose.monitoring.yml --env-file .env.prod up -d >> $LOG_DIR/boot-up.log 2>&1 $BOOT_MARKER"

current_crontab="$(crontab -l 2>/dev/null || true)"

# 기존 마커 줄을 전부 제거한 뒤 현재 정의로 다시 추가 - 시각/경로 변경이
# 재실행만으로 반영되도록 한다.
new_crontab="$(grep -vF "$BACKUP_MARKER" <<< "$current_crontab" | grep -vF "$UPLOADS_MARKER" | grep -vF "$BOOT_MARKER" | grep -vF "$METRICS_MARKER" || true)"
new_crontab="$new_crontab
$BACKUP_LINE
$UPLOADS_LINE
$BOOT_LINE
$METRICS_LINE"

# 앞뒤 빈 줄 정리 후 반영
echo "$new_crontab" | sed '/^$/d' | crontab -

echo "[install-cron] MySQL 백업(매일 20:10 KST = 11:10 UTC) 등록/갱신"
echo "[install-cron] 업로드 이미지 백업(매일 20:15 KST = 11:15 UTC) 등록/갱신"
echo "[install-cron] 부팅 시 스택 자동 기동(@reboot) 등록/갱신"
echo "[install-cron] 컨테이너 메트릭(docker stats -> textfile collector, 1분마다) 등록/갱신"
echo "[install-cron] 완료. 현재 crontab:"
crontab -l
