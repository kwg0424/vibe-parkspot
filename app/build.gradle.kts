import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 릴리스 서명 정보. keystore.properties/*.jks 는 커밋하지 않는다(.gitignore).
// 파일이 없으면 서명 없이 빌드되어 설치할 수 없는 APK 가 나온다.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        load(FileInputStream(keystorePropertiesFile))
    }
}

android {
    namespace = "com.example.parkspot"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.parkspot"
        minSdk = 36
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        // 직접 만든 JNI 코드는 없지만 Compose 의존성(androidx.graphics.path)이 네이티브 라이브러리를
        // ABI 마다 싣는다. 실기기(arm64)용만 남긴다. 해당 라이브러리의 JNI keep 규칙은 AAR 이 직접 제공한다.
        ndk {
            abiFilters += setOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            // R8 최적화. wireswitch / busnowbar 와 같은 설정.
            optimization {
                enable = true
                // kotlin.** 까지 넣으면 R8 이 kotlin.collections 내부 클래스를 잘못 리팩터링해
                // IllegalAccessError 로 크래시할 수 있어 뺐다(androidx.startup 초기화 중 재현됨).
                packageScope = setOf("androidx.**", "kotlinx.**")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.osmdroid.android)
    // 안드로이드 오토 연결 상태(CarConnection)
    implementation(libs.androidx.car.app)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
