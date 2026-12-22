#!/usr/bin/env bash
# 배포로 바뀐 알림 설정을 실행 중인 Prometheus·Alertmanager에 적용한다(cd.yml이 배포 직후 호출).
#
# 설정이 전부 볼륨 마운트라 이미지·compose가 그대로면 `compose up -d`는 두 컨테이너를 건드리지 않는다 -
# 규칙 파일이 바뀌어도 옛 규칙으로 계속 돌고, 새 알림은 조용히 빠진다.
# - rules/는 디렉터리 마운트라 새 파일이 이미 보인다. 읽어들이는 reload만 있으면 된다.
# - prometheus.yml·alertmanager.yml은 파일 하나를 마운트해, git reset이 파일을 새로 만들면 컨테이너는 옛 파일을
#   계속 본다. reload로는 안 되고 재시작해야 새 파일이 다시 마운트된다.
# 무엇이 바뀌었는지는 git 이력이 아니라 컨테이너 안팎의 내용으로 판단한다 - 배포를 재실행해도 결과가 같다.
set -euo pipefail
cd "$(dirname "$0")/.."

PROMETHEUS=${PROMETHEUS_CONTAINER:-quantlime-prod-prometheus}
ALERTMANAGER=${ALERTMANAGER_CONTAINER:-quantlime-prod-alertmanager}
PROMETHEUS_URL=${PROMETHEUS_URL:-http://localhost:9090}
ALERTMANAGER_URL=${ALERTMANAGER_URL:-http://localhost:9093}

same_file() { # 컨테이너, 컨테이너 안 경로, 호스트 경로
  docker exec "$1" cat "$2" | cmp -s - "$3"
}

wait_ready() { # 이름, URL - 재시작 직후 WAL을 읽는 동안은 503이라 최대 90초 기다린다
  for _ in $(seq 45); do
    if curl -fsS -o /dev/null "$2/-/ready" 2>/dev/null; then return 0; fi
    sleep 2
  done
  echo "$1 준비 실패: 90초 안에 ready가 되지 않음" >&2
  return 1
}

if ! same_file "$PROMETHEUS" /etc/prometheus/prometheus.yml monitoring/prometheus/prometheus.yml; then
  echo "prometheus.yml 변경 - Prometheus 재시작"
  docker restart "$PROMETHEUS" >/dev/null
fi
wait_ready Prometheus "$PROMETHEUS_URL"
# 규칙이 잘못됐으면 500과 원인을 돌려주고 옛 규칙을 유지한다 - 본문을 남기고 실패로 끝낸다
curl -sS --fail-with-body -X POST "$PROMETHEUS_URL/-/reload"
echo "Prometheus 규칙 적용 완료"

if ! same_file "$ALERTMANAGER" /etc/alertmanager/alertmanager.yml.template monitoring/alertmanager/alertmanager.yml; then
  echo "alertmanager.yml 변경 - Alertmanager 재시작"
  docker restart "$ALERTMANAGER" >/dev/null
fi
wait_ready Alertmanager "$ALERTMANAGER_URL"
echo "Alertmanager 설정 적용 완료"
