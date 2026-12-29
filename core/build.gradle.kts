plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "com.aiyu.findex.core"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    room {
        schemaDirectory("$projectDir/schemas")
    }

    // The androidTest APK merges our 16 KB-aligned rebuild and the AAR copy; keep ours, as :app does.
    packaging {
        jniLibs {
            pickFirsts += "**/lib7-Zip-JBinding.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    api(libs.dwell) // usage statistics; the ui module sends feedback through it
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics) // follows the same setting as Dwell
    implementation(libs.zip4j)
    implementation(libs.commons.compress)
    implementation(libs.xz) // LZMA/LZMA2 for 7z and .tar.xz
    implementation(libs.sevenzipjbinding) // native 7-Zip: RAR4/RAR5 and all zip methods
    implementation(libs.smbj) // SMB 2/3 client for Windows network shares
    implementation(libs.jsch) // SFTP client over SSH2
    implementation(libs.commons.net) // FTP / FTPS client
    implementation(libs.nanohttpd) // LAN web server for "Share this phone"
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.testing)
}
