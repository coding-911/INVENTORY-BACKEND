# 운영 앱 이미지 (docs/dev/tech-stack.md 3.1). GitHub Actions(release.yml)만 만든다. 개발 PC에서 만든 이미지는 운영에 올리지 않는다
# 빌드 전에 ./gradlew bootJar 결과를 app.jar로 복사해 둔다
FROM eclipse-temurin:25-jre AS layers
WORKDIR /work
COPY app.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:25-jre
# 첨부 폴더(/srv/asset/files)를 서버 디스크와 같은 번호의 사용자로 쓴다(deploy/deploy.sh가 폴더 주인을 맞춘다)
RUN groupadd --system --gid 10001 asset && useradd --system --uid 10001 --gid asset --no-create-home asset
WORKDIR /app
# 잘 안 바뀌는 계층부터 복사해 새 버전에서 바뀐 계층만 다시 받게 한다
COPY --from=layers /work/extracted/dependencies/ ./
COPY --from=layers /work/extracted/spring-boot-loader/ ./
COPY --from=layers /work/extracted/snapshot-dependencies/ ./
COPY --from=layers /work/extracted/application/ ./
USER asset
EXPOSE 8080
ENV TZ=Asia/Seoul JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
