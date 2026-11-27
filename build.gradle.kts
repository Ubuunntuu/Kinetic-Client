import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.tasks.Jar

plugins {
    java
    `java-library`
}

allprojects {
    group = "gg.kinetic"
    version = "0.1.0-alpha"

    repositories {
        mavenCentral()
        maven("https://libraries.minecraft.net/")
        maven("https://repo.spongepowered.org/repository/maven-public/")
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases/")
    }
}

val lwjglVersion = "3.3.4"
val lwjglNatives = "natives-linux"
val asmVersion = "9.7.1"
val mixinVersion = "0.8.7"
val jomlVersion = "1.10.8"
val fastutilVersion = "8.5.15"

val kineticJvmFlags = listOf(
    "--enable-preview",
    "--enable-native-access=ALL-UNNAMED",
    "--add-modules=jdk.incubator.vector",
    "--add-opens=java.base/java.lang=ALL-UNNAMED",
    "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
    "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
    "--add-opens=java.base/java.io=ALL-UNNAMED",
    "--add-opens=java.base/java.net=ALL-UNNAMED",
    "--add-opens=java.base/java.nio=ALL-UNNAMED",
    "--add-opens=java.base/java.util=ALL-UNNAMED",
    "--add-opens=java.base/jdk.internal.loader=ALL-UNNAMED",
    "--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED",
    "--add-exports=java.base/jdk.internal.loader=ALL-UNNAMED",
    "--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED",
    "-XX:+UnlockExperimentalVMOptions",
    "-XX:+UseZGC",
    "-XX:+UseCompactObjectHeaders",
    "-XX:+AlwaysPreTouch",
    "-XX:+DisableExplicitGC"
)

subprojects {
    apply(plugin = "java")
    apply(plugin = "java-library")

    java {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
        withSourcesJar()
    }

    dependencies {
        api(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
        api("org.lwjgl:lwjgl")
        api("org.lwjgl:lwjgl-glfw")
        api("org.lwjgl:lwjgl-opengl")
        api("org.lwjgl:lwjgl-openal")
        api("org.lwjgl:lwjgl-stb")
        api("org.lwjgl:lwjgl-jemalloc")

        runtimeOnly("org.lwjgl:lwjgl::$lwjglNatives")
        runtimeOnly("org.lwjgl:lwjgl-glfw::$lwjglNatives")
        runtimeOnly("org.lwjgl:lwjgl-opengl::$lwjglNatives")
        runtimeOnly("org.lwjgl:lwjgl-openal::$lwjglNatives")
        runtimeOnly("org.lwjgl:lwjgl-stb::$lwjglNatives")
        runtimeOnly("org.lwjgl:lwjgl-jemalloc::$lwjglNatives")

        api("org.ow2.asm:asm:$asmVersion")
        api("org.ow2.asm:asm-tree:$asmVersion")
        api("org.ow2.asm:asm-commons:$asmVersion")
        api("org.ow2.asm:asm-util:$asmVersion")
        api("org.ow2.asm:asm-analysis:$asmVersion")

        api("org.spongepowered:mixin:$mixinVersion")
        api("org.joml:joml:$jomlVersion")
        api("it.unimi.dsi:fastutil:$fastutilVersion")
        api("com.google.guava:guava:33.3.1-jre")
        api("com.google.code.gson:gson:2.11.0")
        api("org.slf4j:slf4j-api:2.0.16")
        runtimeOnly("org.slf4j:slf4j-simple:2.0.16")
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(
            listOf(
                "--enable-preview",
                "--add-modules=jdk.incubator.vector",
                "-Xlint:all",
                "-Xlint:-preview",
                "-Xlint:-incubating", "-Xlint:-restricted"
            )
        )
    }

    tasks.withType<JavaExec>().configureEach {
        jvmArgs(kineticJvmFlags)
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        jvmArgs(kineticJvmFlags)
    }
}

project(":core") {
    description = "Kinetic Shared Core Engine, Bridge API, and Native Linux Tuning"
}

project(":v1_8_9") {
    description = "Minecraft 1.8.9 Java 25 Bootstrap & LWJGL 3.3.4 Bridge"
    dependencies {
        api(project(":core"))
    }

    tasks.register<JavaExec>("runKinetic189") {
        group = "kinetic"
        description = "Launches Kinetic Client 1.8.9 Engine on Java 25 with LWJGL 3.3.4"
        classpath = sourceSets["main"].runtimeClasspath
        mainClass.set("gg.kinetic.v1_8_9.bootstrap.KineticBootstrap")
        jvmArgs(kineticJvmFlags)
        environment("__GL_SYNC_TO_VBLANK", "0")
        environment("vblank_mode", "0")
    }

    tasks.named<Jar>("jar") {
        manifest {
            attributes(
                "Main-Class" to "gg.kinetic.v1_8_9.bootstrap.KineticBootstrap",
                "Premain-Class" to "gg.kinetic.v1_8_9.bootstrap.KineticBootstrap",
                "Agent-Class" to "gg.kinetic.v1_8_9.bootstrap.KineticBootstrap",
                "Can-Redefine-Classes" to "true",
                "Can-Retransform-Classes" to "true",
                "Add-Opens" to "java.base/java.lang java.base/java.lang.invoke java.base/java.nio java.base/jdk.internal.loader"
            )
        }
    }
}

project(":v1_21_11") {
    description = "Minecraft 1.21.11+ Modern Bridge Implementation"
    dependencies {
        api(project(":core"))
    }
}
