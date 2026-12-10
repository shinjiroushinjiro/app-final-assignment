plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.spring") version "2.4.21"
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "example.inquiry"
version = "0.0.1"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // ログインの守り（Spring Security、Apache-2.0）。版は Spring Boot の管理に任せる
    implementation("org.springframework.boot:spring-boot-starter-security")

    // データベース: DB への接続（jdbc）と、表を SQL のファイルで作る道具（Flyway）
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-mysql")
    // JDBC ドライバー（LGPL）。版は Spring Boot の管理に任せる
    runtimeOnly("org.mariadb.jdbc:mariadb-java-client")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        // 警告もエラーにする（見逃さないため）
        allWarningsAsErrors = true
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// 通常の test は、DB を使う試験（印 "db"）を飛ばす。DB が無くても、build が通るように。
tasks.test {
    useJUnitPlatform {
        excludeTags("db")
    }
}

// DB を使う試験だけを動かす。先に、MySQL（docker compose up -d）が要る。
// 試験用のデータベース（<名前>_test）にだけ触る。
tasks.register<Test>("dbTest") {
    description = "DB（MySQL）を使う試験を動かす"
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("db")
    }
    shouldRunAfter(tasks.test)
}
