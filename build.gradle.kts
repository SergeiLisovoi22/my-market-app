plugins {
    base
    id("org.springframework.boot") version "3.3.13" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
    id("org.openapi.generator") version "7.12.0" apply false
}

allprojects {
    group = "ru.yandex.practicum"
    version = "0.0.1-SNAPSHOT"
    repositories { mavenCentral() }
}

tasks.named("check") { dependsOn(":market-app:check", ":payment-service:check") }
tasks.named("assemble") { dependsOn(":market-app:assemble", ":payment-service:assemble") }
tasks.named("clean") { dependsOn(":market-app:clean", ":payment-service:clean") }
tasks.wrapper {
    gradleVersion = "8.8"
    distributionType = Wrapper.DistributionType.BIN
}
