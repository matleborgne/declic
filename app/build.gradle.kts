import java.util.Properties

plugins { id("com.android.application") }

// Clé de signature : fichier cle.properties à la racine (jamais versionné), voir LISEZ-MOI.md.
val cle = Properties().apply { rootProject.file("cle.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "app.declic"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.declic"
        minSdk = 31
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.0"
    }
    signingConfigs {
        if (cle.isNotEmpty()) create("declic") {
            storeFile = rootProject.file(cle.getProperty("fichier"))
            storePassword = cle.getProperty("motdepasse")
            keyAlias = cle.getProperty("alias", "declic")
            keyPassword = cle.getProperty("motdepasse")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles("proguard-rules.pro")
            signingConfig = signingConfigs.findByName("declic")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
