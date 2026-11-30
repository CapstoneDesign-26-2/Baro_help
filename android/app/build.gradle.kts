import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val whisperSource = providers.gradleProperty("whisperCppDir").orNull

android {
    if (whisperSource != null) {
        ndkVersion = "25.2.9519653"
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
        defaultConfig {
            ndk { abiFilters += "arm64-v8a" }
            externalNativeBuild {
                cmake { arguments += "-DWHISPER_CPP_DIR=" + rootProject.file(whisperSource).invariantSeparatorsPath }
            }
        }
    }

    namespace = "com.barohelp.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.barohelp.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 요청 해석 평가 세트와 채점은 기기 평가와 PC 평가(JVM)가 함께 쓴다.
    sourceSets {
        getByName("test").kotlin.directories.add("src/evalShared/java")
        getByName("androidTest").kotlin.directories.add("src/evalShared/java")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // LiteRT-LM 0.17 이상은 Kotlin 2.4 메타데이터로 배포되어 현재 컴파일러가 읽도록 검사를 건너뛴다.
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    implementation(libs.mlkit.text.korean)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // android.jar의 org.json은 JVM 테스트에서 동작하지 않아 PC 평가가 실제 구현을 쓴다.
    testImplementation("org.json:json:20240303")

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(libs.litertlm.android)

    constraints {
        implementation(libs.androidx.lifecycle.runtime.android) {
            because("AGP 9.5에서 Lifecycle의 Lint 검사기를 실행할 수 있는 버전으로 맞춘다")
        }
    }
}
