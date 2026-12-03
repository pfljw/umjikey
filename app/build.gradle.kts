import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signing = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "app.umjikey"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.umjikey"
        minSdk = 29
        targetSdk = 34
        versionCode = 10
        versionName = "0.8.0"
    }

    // 서명 키는 저장소에 올리지 않는다. keystore.properties가 있을 때만 그 키로 서명하고,
    // 없으면 디버그 빌드는 기본 디버그 키로, 릴리스 빌드는 서명 없이 만들어진다.
    signingConfigs {
        if (signing.getProperty("storeFile") != null) {
            create("local") {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("local")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfigs.findByName("local")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("umjikey.shots", layout.buildDirectory.dir("shots").get().asFile.path)
                // 화면 캡처용 한글 글꼴 경로(없으면 기본 글꼴): -Pumjikey.font=/path/font.ttf
                (project.findProperty("umjikey.font") as String?)?.let { f -> it.systemProperty("umjikey.font", f) }
            }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
