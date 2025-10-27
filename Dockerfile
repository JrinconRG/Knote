FROM eclipse-temurin:22-jdk
WORKDIR /opt/app
COPY target/*.jar app.jar
EXPOSE 8080
ENV PORT=8080
ENV SPRING_DATA_MONGODB_URI=mongodb://mongo:27017/dev
ENTRYPOINT ["java", "-jar", "app.jar"]
