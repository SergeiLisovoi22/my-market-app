plugins {
    java
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    id("org.openapi.generator")
}
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-client")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")
    implementation("org.springframework.boot:spring-boot-starter-data-redis-reactive")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    implementation("org.openapitools:jackson-databind-nullable:0.2.6")
    runtimeOnly("io.r2dbc:r2dbc-h2")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("io.projectreactor:reactor-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.jsoup:jsoup:1.18.3")
    testImplementation("org.testcontainers:testcontainers")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
val generated = layout.buildDirectory.dir("generated/openapi")
openApiGenerate {
    generatorName.set("java")
    library.set("webclient")
    inputSpec.set(rootProject.file("openapi/payments.yaml").absolutePath)
    outputDir.set(generated.get().asFile.absolutePath)
    apiPackage.set("ru.yandex.practicum.mymarket.payment.generated.api")
    modelPackage.set("ru.yandex.practicum.mymarket.payment.generated.model")
    invokerPackage.set("ru.yandex.practicum.mymarket.payment.generated")
    configOptions.set(mapOf("useJakartaEe" to "true", "openApiNullable" to "false",
        "serializationLibrary" to "jackson", "annotationLibrary" to "none", "dateLibrary" to "java8"))
    generateApiTests.set(false)
    generateModelTests.set(false)
}
sourceSets.main { java.srcDir(generated.map { it.dir("src/main/java") }) }
tasks.named("compileJava") { dependsOn(tasks.named("openApiGenerate")) }
tasks.withType<Test> { useJUnitPlatform() }
tasks.bootJar { archiveFileName.set("market-app.jar") }
