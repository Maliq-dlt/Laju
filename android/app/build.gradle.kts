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
}

android {
    namespace = "id.laju"
    compileSdk = 37

    defaultConfig {
        applicationId = "id.laju.prototype"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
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
    constraints {
        libs.bundles.toolFixes.get().forEach { add("androidLintTool", it) }
        add("androidLintTool", libs.httpclient)
    }
}
