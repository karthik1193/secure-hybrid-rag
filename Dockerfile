# ---- Stage 1: build (full JDK + Maven, thrown away after) ----
# Runs on the BUILD machine's own architecture (arm64 on a Mac, amd64 in CI), never emulated:
# a jar is platform-independent bytecode, so only the runtime stage needs the target platform.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk AS build
WORKDIR /app

# Dependencies first: this layer is cached until pom.xml changes, so code-only changes rebuild fast.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline

# Then the code. Tests already ran in CI, so skip them here.
COPY src/ src/
RUN ./mvnw -B -q package -DskipTests

# ---- Stage 2: runtime (JRE + jar only, this is what ships) ----
# Uses the TARGET platform from --platform linux/amd64 (what Cloud Run runs).
FROM eclipse-temurin:21-jre
WORKDIR /app

# Never run as root: if the app were compromised, it can't modify the image or install tools.
RUN useradd --system --uid 1001 app
COPY --from=build /app/target/*.jar app.jar
USER app

# Cloud Run sends traffic to $PORT (8080 by default).
EXPOSE 8080
# Size the heap from the container's memory limit, not the host's.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
