# 멀티스테이지 빌드 - 빌더 이미지에만 JDK+Gradle 캐시가 남고,
# 런타임 이미지는 JRE + jar 하나만 담아 이미지 크기를 줄인다.
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /workspace

# 의존성 레이어 캐시: 소스 복사 전에 gradle 설정 파일만 먼저 복사해
# build.gradle이 안 바뀌면 이후 소스만 바뀐 재빌드에서 의존성 다운로드를
# 다시 하지 않도록 한다.
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
# 새 Gradle 모듈을 추가하면 아래 build.gradle COPY와 소스 COPY(아래쪽 `COPY api api` 목록)
# 두 곳 모두에 한 줄씩 추가해야 한다. 빠뜨리면 Gradle 빌드는 통과하는데 이미지 빌드에서만
# 실패한다(PR #75) - CI의 docker-backend 잡이 PR 단계에서 잡아준다.
COPY api/build.gradle api/build.gradle
COPY core/build.gradle core/build.gradle
COPY common/build.gradle common/build.gradle
COPY event/build.gradle event/build.gradle
COPY batch/build.gradle batch/build.gradle
COPY client-support/build.gradle client-support/build.gradle
COPY tosspayments/build.gradle tosspayments/build.gradle
COPY dart/build.gradle dart/build.gradle
COPY kis/build.gradle kis/build.gradle
COPY tradingview/build.gradle tradingview/build.gradle
COPY upbit/build.gradle upbit/build.gradle
COPY slack/build.gradle slack/build.gradle
COPY telegram/build.gradle telegram/build.gradle
COPY youtube/build.gradle youtube/build.gradle
COPY naver/build.gradle naver/build.gradle
COPY python/build.gradle python/build.gradle
COPY firebase/build.gradle firebase/build.gradle
COPY toss/build.gradle toss/build.gradle
COPY sync/build.gradle sync/build.gradle
COPY oauth/build.gradle oauth/build.gradle
COPY s3/build.gradle s3/build.gradle
RUN ./gradlew --version

COPY api api
COPY core core
COPY common common
COPY event event
COPY batch batch
COPY client-support client-support
COPY tosspayments tosspayments
COPY dart dart
COPY kis kis
COPY tradingview tradingview
COPY upbit upbit
COPY slack slack
COPY telegram telegram
COPY youtube youtube
COPY naver naver
COPY python python
COPY firebase firebase
COPY toss toss
COPY sync sync
COPY oauth oauth
COPY s3 s3
RUN ./gradlew :api:bootJar -x test --no-daemon

FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app

# bootJar만 매칭시키기 위해 *-SNAPSHOT.jar 글롭을 쓴다(plain jar는
# spring-projects 컨벤션상 *-plain.jar로 끝나 자동으로 제외됨).
COPY --from=builder /workspace/api/build/libs/*-SNAPSHOT.jar app.jar

ENV SPRING_PROFILES_ACTIVE=prod
# 컨테이너 베이스 이미지의 JVM 기본 타임존은 UTC다. 스케줄러(@Scheduled)는
# zone="Asia/Seoul"을 명시해 안전하지만, 등락률 계산 경로(PreviousCloseCache,
# DailyPriceService 등)의 LocalDate.now()는 그렇지 않아 00:00~08:59 KST
# 구간(=UTC 기준 전날)에 날짜 경계가 하루 밀려 전전일 종가를 전일 종가로
# 잘못 쓰는 문제가 있었다(2026-07-15 세션에서 로컬 개발환경 재현 중 발견 -
# 로컬 macOS는 OS 타임존이 이미 KST라 증상이 안 보였지만, TZ 미설정
# 컨테이너에서는 실제로 발생). 근본 수정은 모든 날짜 경계 로직을
# Asia/Seoul 기준으로 명시하는 것이지만, 컨테이너 자체의 기본 타임존을
# 맞춰두면 향후 유사한 실수(새 코드에서 LocalDate.now() 사용)도 한 번에
# 방어된다.
ENV TZ=Asia/Seoul
EXPOSE 8080

# -Xmx 고정값 대신 컨테이너 메모리 제한(docker-compose.prod.yml의
# mem_limit)의 비율로 힙을 잡는다 - 이전엔 JVM이 컨테이너 제한을 못 보고
# 호스트 전체 RAM 기준으로 힙을 잡아, 컨테이너 mem_limit을 나중에 조정해도
# JVM 힙 크기가 따라가지 못하는 구조였다(2026-08-17 감사). 75%는 JVM
# 외 오버헤드(메타스페이스/스레드 스택/네이티브 버퍼)를 위한 여유분.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
