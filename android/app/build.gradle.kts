buildscript {
    // Security floors for AGP and lint transitives. See docs/references/UPSTREAM_REGISTER.md.
    configurations.classpath { resolutionStrategy.activateDependencyLocking() }
    dependencies {
        constraints {
            libs.bundles.toolFixes.get().forEach { add("classpath", it) }
            add("classpath", libs.jdom)
            add("classpath", libs.jose4j)
            add("classpath", libs.kotlin.gradle)
        }
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

room {
    // Exported schemas are reviewed in git; every version bump needs a tested migration.
    schemaDirectory("$projectDir/schemas")
}

android {
    namespace = "id.laju"
    compileSdk = 37

    defaultConfig {
        applicationId = "id.laju.prototype"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "id.laju.preview.RoomIntegrationRunner"
        versionCode = 1
        versionName = "0.1"
        // Backend endpoint from ~/.gradle/gradle.properties or -P flags; never committed. Empty = local-only.
        // The publishable (anon) key is public by design; protection comes from RLS + closed signup.
        fun prop(name: String) = providers.gradleProperty(name).getOrElse("").replace("\"", "")
        buildConfigField("String", "SUPABASE_URL", "\"${prop("laju.supabaseUrl")}\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"${prop("laju.supabasePublishableKey")}\"")
    }

    // Supabase configuration is optional for the standalone demo. Never embed privileged keys.
    val endpoint = providers.gradleProperty("laju.supabaseUrl").orNull.orEmpty()
    val publicKey = providers.gradleProperty("laju.supabasePublishableKey").orNull.orEmpty()
    if (endpoint.isNotEmpty() || publicKey.isNotEmpty()) {
        require(Regex("https://[a-z0-9-]+[.]supabase[.]co/?").matches(endpoint)) {
            "Isi URL HTTPS proyek Supabase saja, tanpa path atau parameter."
        }
        require(Regex("sb_publishable_[A-Za-z0-9_-]+").matches(publicKey)) {
            "Gunakan publishable key Supabase (sb_publishable_), jangan gunakan secret atau service_role."
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.coroutines.android)
    implementation(libs.work.runtime)
    implementation(libs.play.services.location)

    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.orgjson)

    constraints {
        libs.bundles.toolFixes.get().forEach {
            add("androidLintTool", it)
            add("ksp", it) // Room compiler classpath gets the same security floor (build-time only)
        }
        add("androidLintTool", libs.httpclient)
    }
}
