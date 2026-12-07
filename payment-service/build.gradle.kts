plugins {
    java
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    id("org.openapi.generator")
}
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("io.projectreactor:reactor-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
val generated = layout.buildDirectory.dir("generated/openapi")
openApiGenerate {
    generatorName.set("spring")
    library.set("spring-boot")
    inputSpec.set(rootProject.file("openapi/payments.yaml").absolutePath)
    outputDir.set(generated.get().asFile.absolutePath)
    apiPackage.set("ru.yandex.practicum.payment.generated.api")
    modelPackage.set("ru.yandex.practicum.payment.generated.model")
    configOptions.set(mapOf("useSpringBoot3" to "true", "reactive" to "true",
        "generatedConstructorWithRequiredArgs" to "false", "interfaceOnly" to "false", "delegatePattern" to "true", "useTags" to "true",
        "openApiNullable" to "false", "annotationLibrary" to "none", "documentationProvider" to "none"))
    // Generate the API, concrete HTTP controller, delegate interface and model classes;
    // do not generate a second Spring Boot application or build files.
    globalProperties.set(mapOf("apis" to "", "models" to "", "supportingFiles" to "ApiUtil.java"))
    generateApiTests.set(false)
    generateModelTests.set(false)
}
sourceSets.main { java.srcDir(generated.map { it.dir("src/main/java") }) }
tasks.named("compileJava") { dependsOn(tasks.named("openApiGenerate")) }
tasks.withType<Test> { useJUnitPlatform() }
tasks.bootJar { archiveFileName.set("payment-service.jar") }
