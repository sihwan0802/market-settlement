FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /app
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# 빈 클래스로 먼저 빌드해 jar까지 모두 받아 둔다 (dependencies 태스크는 jar를 받지 않는다)
RUN mkdir -p src/main/java && echo 'class Warmup { public static void main(String[] a) {} }' > src/main/java/Warmup.java \
  && ./gradlew --no-daemon bootJar && rm -rf src build
COPY src src
RUN ./gradlew --no-daemon bootJar -x test
# 의존성 층과 코드 층을 나눠서, 코드만 바뀌면 의존성 층은 캐시를 재사용한다
RUN java -Djarmode=tools -jar build/libs/*.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
USER app
COPY --from=build /app/extracted/dependencies/ ./
COPY --from=build /app/extracted/spring-boot-loader/ ./
COPY --from=build /app/extracted/snapshot-dependencies/ ./
COPY --from=build /app/extracted/application/ ./
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health || exit 1
# 컨테이너 메모리 한도의 75%까지 힙 사용 (기본값은 25%)
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "org.springframework.boot.loader.launch.JarLauncher"]
