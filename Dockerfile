# build stage: compiles the jar with the maven wrapper
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app

# copy only the maven bits first so the deps layer gets cached
COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline

# now the source, this layer changes on every code edit
COPY src src
RUN ./mvnw -q -B -DskipTests package

# runtime stage: just a jre, no maven or jdk
FROM eclipse-temurin:21-jre
WORKDIR /app

# run as a normal user, not root
RUN groupadd --system payday && useradd --system --gid payday --no-create-home payday
COPY --from=build --chown=payday:payday /app/target/payday.jar /app/payday.jar
USER payday

EXPOSE 8080

# heap is sized off the container memory limit instead of the host ram
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

# sh -c so JAVA_OPTS gets expanded, exec so java is pid 1 and gets the SIGTERM
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/payday.jar \"$@\"", "--"]
