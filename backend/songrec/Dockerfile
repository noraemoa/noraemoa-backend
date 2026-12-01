# 1단계: 빌드 (JDK + Gradle wrapper)
# 실행 JRE와 같은 버전으로 고정. 태그는 같은 이름으로 다시 올라올 수 있어(2026-11-30 재푸시 확인)
# 2026-11-24 당시 linux/amd64 이미지의 다이제스트까지 고정한다 (amd64 전용)
FROM eclipse-temurin:17.0.21.1_2-jdk@sha256:efa5ebe04b1edb11dacfdd0b126150a15457b514e4b72c71c8ce526656d0bef0 AS build
WORKDIR /workspace
# 의존성 설정 파일만 먼저 복사해 의존성 다운로드 레이어를 캐시한다 (소스만 바뀌면 재다운로드 안 함)
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null
COPY src src
RUN ./gradlew bootJar -x test --no-daemon

# 2단계: 실행 (JRE만, 빌드 도구·소스 제외)
# 측정 전후에 JRE가 바뀌지 않게 버전 태그 + 다이제스트로 고정한다 (베이스라인 측정 때 쓴 2026-11-24 이미지, linux/amd64)
FROM eclipse-temurin:17.0.21.1_2-jre@sha256:ed52690644b501b24e9160c3483d03bf447989ff20a8b124aa78bfea682be283
WORKDIR /app
COPY --from=build /workspace/build/libs/*-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
