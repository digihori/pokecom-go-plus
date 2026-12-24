plugins { kotlin("multiplatform") version "2.4.21" }

repositories { mavenCentral() }
val engine = providers.gradleProperty("engine").isPresent
if (engine) layout.buildDirectory.set(file("build/engine"))

kotlin {
    jvmToolchain(21)
    jvm()
    js {
        browser()
        binaries.executable()
    }
    if (!providers.gradleProperty("direct").isPresent) sourceSets.jsMain { kotlin.exclude("Direct.kt") }
    sourceSets.commonMain {
        kotlin.srcDir("../src/commonMain/kotlin/com/digihori/pgp/core")
        kotlin.srcDir("../../desktopApp/src/main/kotlin")
        kotlin.include("com/digihori/pgp/desktop/basic/DesktopOldBasicTransferAdapter.kt")
        kotlin.include(
            "*.kt", "wav/*.kt", "source/basic/*.kt", "rom/RomSet.kt",
            "api/MachineDefinition.kt", "api/RamMode.kt", "emulator/machine/pc1360/S2JapaneseText.kt",
            "emulator/machine/pc1261/Pc1261Family.kt", "emulator/machine/pc1401/Pc1401Family.kt",
            "emulator/machine/*/*BasicTokenizer.kt", "emulator/machine/*/*BasicCodec.kt",
            "emulator/machine/pc1245/Pc1245BasicDetokenizer.kt",
            "emulator/machine/pc1245/Pc1245BasicDialect.kt",
            "emulator/machine/pc1251/Pc1251Family.kt", "emulator/machine/pc14xx/Pc14xxModel.kt",
        )
        for (id in listOf("1245", "1261", "1350", "1360", "1401")) {
            kotlin.include("emulator/machine/pc$id/Pc${id}Rom.kt")
        }
        if (engine) kotlin.exclude("*Probe.kt")
    }
}

val jvmMain = kotlin.targets.getByName("jvm").compilations.getByName("main")
tasks.register<JavaExec>("probeJvm") {
    classpath(jvmMain.output.allOutputs, jvmMain.runtimeDependencyFiles)
    mainClass.set("ProbeKt")
}
