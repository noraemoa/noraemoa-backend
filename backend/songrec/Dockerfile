# 1단계: 빌드 (JDK + Gradle wrapper)
# 실행 JRE와 같은 버전으로 고정 (2026-11-24 기준 17-jdk와 같은 다이제스트 efa5ebe0...)
FROM eclipse-temurin:17.0.21.1_2-jdk AS build
WORKDIR /workspace
# 의존성 설정 파일만 먼저 복사해 의존성 다운로드 레이어를 캐시한다 (소스만 바뀌면 재다운로드 안 함)
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon > /dev/null
COPY src src
RUN ./gradlew bootJar -x test --no-daemon

# 2단계: 실행 (JRE만, 빌드 도구·소스 제외)
# 측정 전후에 JRE가 바뀌지 않게 정확한 버전으로 고정한다 (2026-11-24 기준 17-jre와 같은 다이제스트 ed526906...)
FROM eclipse-temurin:17.0.21.1_2-jre
WORKDIR /app
COPY --from=build /workspace/build/libs/*-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
