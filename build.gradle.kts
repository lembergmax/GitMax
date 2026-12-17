import java.time.Duration
import java.util.Properties
import java.util.zip.ZipFile

// Single-Modul-Projekt (wie RechenMax): Das Application-Plugin wird auf das Wurzelprojekt angewendet,
// es gibt kein ":app"-Unterprojekt, Gradle-Aufgaben sind unpräfixiert (./gradlew assembleDebug) und
// die Quellen liegen unter src/ im Wurzelverzeichnis.
plugins {
    alias(libs.plugins.android.application)
    jacoco
}

// Release-Signierung wird aus local.properties (nicht eingecheckt) oder Umgebungsvariablen
// gelesen, damit ein sauberer Checkout / CI ohne im IDE-Zustand liegenden Keystore signieren kann.
// Setze RELEASE_STORE_FILE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD.
val keystoreProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) {
        f.inputStream().use { load(it) }
    }
}
fun secret(name: String): String? = keystoreProperties.getProperty(name) ?: System.getenv(name)
val hasReleaseSigning = secret("RELEASE_STORE_FILE") != null

android {
    namespace = "de.lembergmax.gitmax"
    compileSdk = 36
    // Fest auf eine Version, die im SDK von Android Studio (D:\Android\Sdk) liegt, damit die
    // Synchronisierung nicht erst eine andere Build-Tools-Version nachladen muss.
    buildToolsVersion = "36.1.0"

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(secret("RELEASE_STORE_FILE")!!)
                storePassword = secret("RELEASE_STORE_PASSWORD")
                keyAlias = secret("RELEASE_KEY_ALIAS")
                keyPassword = secret("RELEASE_KEY_PASSWORD")
            }
        }
    }

    defaultConfig {
        applicationId = "de.lembergmax.gitmax"
        // 34 statt 29 wie bei den Schwesterprojekten: JGit 6/7 nutzt Java-API, die erst die
        // Java-17-Klassenbibliothek ab Android 14 mitbringt (z. B. InputStream.readNBytes → API 33).
        minSdk = 34
        targetSdk = 36
        versionCode = 12
        versionName = "0.9.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // TEST_BUILD lockert FLAG_SECURE (Screenshots der Prüfläufe auf dem Emulator) und schaltet zusätzliche Protokollzeilen
        // der Git-Engine ein (Fehlerstapel, Paketgrößen des Klons). Klartext-HTTP hängt nicht daran: Es gilt in allen
        // Build-Typen gleich (siehe TransportPolicy). Nur debug und minified setzen es; der Release-Build hat es aus.
        debug {
            buildConfigField("boolean", "TEST_BUILD", "true")
            // Die Unit-Tests schreiben ihre JaCoCo-Messung nach build/outputs/unit_test_code_coverage (siehe jacocoUnitTestReport).
            enableUnitTestCoverage = true
        }
        release {
            buildConfigField("boolean", "TEST_BUILD", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            // Signierkonfiguration nur setzen, wenn ein Keystore konfiguriert ist – sonst bleibt
            // der Release-Build unsigniert (z. B. CI-Rauchtest), statt an einer fehlenden storeFile
            // zu scheitern.
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        // Wie "release" (R8 an), aber debug-signiert, damit die Instrumentierungstests gegen die
        // geschrumpfte und obfuskierte App laufen: ./gradlew -PtestBuildType=minified connectedAndroidTest
        // Bewusst NICHT debuggbar: sonst schaltet R8 Optimierung und Obfuskation ab, und der Test
        // prüfte nicht mehr, was er prüfen soll. Die Tests brauchen Zugriff auf App-Klassen, deshalb
        // liegt eine zusätzliche Keep-Regel an.
        create("minified") {
            initWith(getByName("release"))
            buildConfigField("boolean", "TEST_BUILD", "true")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                "proguard-test-rules.pro"
            )
        }
    }

    // Fixtures für Gerätetests (src/testSupport): Die JGit-Aufrufe gehören in die App, damit R8 im Build-Typ
    // minified sie zusammen mit der Engine sieht. Nur in debug und minified, nie im Release.
    sourceSets {
        getByName("debug") { java.srcDir("src/testSupport/java") }
        getByName("minified") { java.srcDir("src/testSupport/java") }
        // Der LFS-Testserver dient den JVM-Tests und den Gerätetests.
        getByName("test") { java.srcDir("src/sharedTest/java") }
        getByName("androidTest") { java.srcDir("src/sharedTest/java") }
    }

    testBuildType = providers.gradleProperty("testBuildType").getOrElse("debug")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    androidResources {
        // GitMax spricht Englisch (Standard) und Deutsch; die übrigen Übersetzungen der Bibliotheken bleiben draußen.
        localeFilters += listOf("en", "de")
    }

    lint {
        // Fehler brechen den Build ab; abgeschaltet ist nur, was für dieses Projekt nichts aussagt:
        disable += setOf(
            // Deutsche Texte werden gegen englische Wörterbücher geprüft („Committen“, „Autor“).
            "Typos",
            // Versionen sind bewusst festgelegt und geprüft; Aktualisierungen entscheidet Max.
            "GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion",
            // Die verbliebenen Zahlentexte sind Wendungen („3 ausgewählt“, „2 voraus“), keine Substantive mit Zähler.
            "PluralsCandidate",
            // Fragment-Wurzeln malen den Hintergrund selbst: Material-Übergänge überblenden sonst die Seiten.
            "Overdraw",
            // Stammt aus JGit (nur für http.sslVerify=false); GitMax setzt das nie und isoliert die Git-Konfiguration.
            "TrustAllX509TrustManager"
        )
    }

    packaging {
        resources {
            // JGit und Apache MINA SSHD bringen gleichnamige Metadaten mit; sie werden zur Laufzeit
            // nicht gelesen. META-INF/services/** wird von AGP standardmäßig zusammengeführt.
            excludes += setOf(
                "/META-INF/AL2.0",
                "/META-INF/LGPL2.1",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/INDEX.LIST",
                "/META-INF/*.kotlin_module",
                "/META-INF/versions/**",
                "**/module-info.class",
                "/about.html",
                "/plugin.properties",
                // OSGi-Metadaten (Übersetzungen der Eclipse-Plugin-Beschreibung), nur in Eclipse nutzbar.
                // Die Meldungstexte von JGit (org/eclipse/jgit/internal/JGitText*.properties) bleiben.
                "/OSGI-INF/**"
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric (Oberflächen-Tests auf der JVM) braucht die Ressourcen der App.
        unitTests.isIncludeAndroidResources = true
    }

    testCoverage {
        jacocoVersion = "0.8.16"
    }
}

// Test-Abdeckung (JaCoCo) der JVM-Unit-Tests. Der Bericht (HTML und XML) liegt unter build/reports/jacoco/jacocoUnitTestReport.
// Nicht gemessen wird, was kein App-Code ist: die von Android erzeugten Klassen (R, BuildConfig), die generierten View-Bindings,
// die Debug-Galerie (nur im Debug-Build) und die Fixtures für die Gerätetests (src/testSupport).
val coverageExcludes = listOf(
    "**/R.class",
    "**/R\$*.class",
    "**/BuildConfig.class",
    "de/lembergmax/gitmax/databinding/**",
    "de/lembergmax/gitmax/debug/**",
    "de/lembergmax/gitmax/testsupport/**"
)
val coverageClasses = fileTree(layout.buildDirectory.dir("intermediates/javac/debug/compileDebugJavaWithJavac/classes")) {
    exclude(coverageExcludes)
}
val coverageData = files(
    layout.buildDirectory.file("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec"),
    layout.buildDirectory.file("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTestRobolectric.exec")
)

jacoco {
    toolVersion = "0.8.16"
}

// Robolectric trägt beim Start eigene Sicherheits-Anbieter in die JVM ein; Tests, die danach in derselben JVM mit javax.crypto
// arbeiten, scheitern (siehe RunsOnRobolectric). Deshalb läuft testDebugUnitTest ohne die Robolectric-Tests und
// testDebugUnitTestRobolectric nur mit ihnen, jedes in einer eigenen JVM.
val robolectricCategory = "de.lembergmax.gitmax.RunsOnRobolectric"
// Ein Test, der auf etwas wartet, das nie kommt, hängt sonst ohne Ende (unter Robolectric laufen manche Fristen nicht ab).
tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(20))
    // Aus dem Protokoll soll hervorgehen, warum ein Test fiel, nicht nur in welcher Zeile (auf CI ist oft nur das Protokoll da).
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
}
afterEvaluate {
    val unitTests = tasks.named<Test>("testDebugUnitTest")
    unitTests.configure {
        useJUnit {
            excludeCategories(robolectricCategory)
        }
    }
    tasks.register<Test>("testDebugUnitTestRobolectric") {
        group = "verification"
        description = "Führt die Unit-Tests aus, die Robolectric brauchen (Oberfläche und Android-Hülle)."
        val source = unitTests.get()
        testClassesDirs = source.testClassesDirs
        classpath = source.classpath
        useJUnit {
            includeCategories(robolectricCategory)
        }
        // Jede Android-Fassung, die Robolectric lädt, braucht viel Speicher; mit den 512 MB von Gradle stürzt die JVM ab.
        maxHeapSize = "2g"
        // BitmapFactory.decodeFile greift beim Schließen der Datei per Reflection in java.io; ohne das scheitert jedes Bild.
        jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED")
        extensions.configure<JacocoTaskExtension> {
            // Robolectric lädt Klassen über eigene Klassenlader; ohne diese Angaben fehlen sie im Bericht.
            isIncludeNoLocationClasses = true
            excludes = listOf("jdk.internal.*")
            setDestinationFile(
                layout.buildDirectory.file("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTestRobolectric.exec").get().asFile
            )
        }
    }
}

val jacocoUnitTestReport = tasks.register<JacocoReport>("jacocoUnitTestReport") {
    group = "verification"
    description = "Erzeugt den JaCoCo-Bericht der JVM-Unit-Tests."
    dependsOn("testDebugUnitTest", "testDebugUnitTestRobolectric")
    executionData.setFrom(coverageData)
    classDirectories.setFrom(coverageClasses)
    sourceDirectories.setFrom(layout.projectDirectory.dir("src/main/java"))
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

// Untergrenzen je Paket (Zeilen, Zweige). Sie sind der Stand der letzten Messung und wachsen mit den Tests mit: Die Abdeckung darf
// nicht mehr sinken. Wer Tests ergänzt, hebt die Werte im selben Pull Request an. Pakete ohne Eintrag sind noch ohne Test. Auf dem
// CI-Rechner (Linux) misst JaCoCo in `git` und `ops` bis zu einem Prozentpunkt weniger als hier (zeitabhängige Zweige): Die Werte dort
// liegen deshalb zwei Punkte unter der lokalen Messung.
val coverageFloors = mapOf(
    "de.lembergmax.gitmax.domain" to (0.98 to 0.93),
    "de.lembergmax.gitmax.domain.markdown" to (0.97 to 0.90),
    "de.lembergmax.gitmax.domain.model" to (0.98 to 0.94),
    "de.lembergmax.gitmax.domain.syntax" to (0.99 to 0.94),
    "de.lembergmax.gitmax.crash" to (0.96 to 0.94),
    "de.lembergmax.gitmax.ui.ci" to (0.95 to 0.80),
    "de.lembergmax.gitmax.ui.backup" to (0.92 to 0.55),
    "de.lembergmax.gitmax.download" to (0.95 to 0.86),
    "de.lembergmax.gitmax.ui.releases" to (0.93 to 0.82),
    "de.lembergmax.gitmax.ui.crash" to (0.98 to 1.00),
    "de.lembergmax.gitmax.git" to (0.87 to 0.76),
    "de.lembergmax.gitmax.git.lfs" to (0.88 to 0.69),
    "de.lembergmax.gitmax.git.ssh" to (0.92 to 0.79),
    "de.lembergmax.gitmax.git.signing" to (0.90 to 0.83),
    "de.lembergmax.gitmax.ops" to (0.91 to 0.81),
    "de.lembergmax.gitmax.update" to (0.88 to 0.79),
    "de.lembergmax.gitmax.ui.update" to (0.86 to 0.70),
    "de.lembergmax.gitmax.ui.forge" to (0.89 to 0.78),
    "de.lembergmax.gitmax.ui.advanced" to (0.94 to 0.83),
    "de.lembergmax.gitmax.ui.files" to (0.94 to 0.92),
    "de.lembergmax.gitmax.ui.viewer" to (0.95 to 0.86),
    "de.lembergmax.gitmax.ui.discover" to (0.95 to 0.86),
    "de.lembergmax.gitmax.ui.lock" to (0.97 to 0.92),
    "de.lembergmax.gitmax.provider" to (0.92 to 0.86),
    "de.lembergmax.gitmax.repository" to (0.94 to 0.79),
    "de.lembergmax.gitmax.storage" to (0.86 to 0.83),
    "de.lembergmax.gitmax.ui.accounts" to (0.95 to 0.90),
    "de.lembergmax.gitmax.ui.activity" to (0.88 to 0.86),
    "de.lembergmax.gitmax.ui.common" to (0.84 to 0.74),
    "de.lembergmax.gitmax.ui.picker" to (0.83 to 0.62),
    "de.lembergmax.gitmax.ui.local" to (0.95 to 0.84),
    "de.lembergmax.gitmax.ui.repo" to (0.96 to 0.86),
    "de.lembergmax.gitmax.ui.search" to (0.93 to 0.84),
    "de.lembergmax.gitmax.ui.settings" to (0.92 to 0.84),
    "de.lembergmax.gitmax.ui.ssh" to (0.93 to 0.85),
    "de.lembergmax.gitmax.ui.workspace" to (0.89 to 0.77),
    "de.lembergmax.gitmax.ui.sync" to (0.92 to 0.75),
    "de.lembergmax.gitmax.widget" to (0.92 to 0.86),
    "org.eclipse.jgit.lib" to (0.90 to 0.91)
)

val jacocoUnitTestVerification = tasks.register<JacocoCoverageVerification>("jacocoUnitTestVerification") {
    group = "verification"
    description = "Bricht ab, wenn die Abdeckung eines Pakets unter seine Untergrenze fällt."
    dependsOn("testDebugUnitTest", "testDebugUnitTestRobolectric")
    executionData.setFrom(coverageData)
    classDirectories.setFrom(coverageClasses)
    sourceDirectories.setFrom(layout.projectDirectory.dir("src/main/java"))
    violationRules {
        coverageFloors.forEach { (pkg, floor) ->
            rule {
                element = "PACKAGE"
                includes = listOf(pkg)
                limit {
                    counter = "LINE"
                    value = "COVEREDRATIO"
                    minimum = floor.first.toBigDecimal()
                }
                limit {
                    counter = "BRANCH"
                    value = "COVEREDRATIO"
                    minimum = floor.second.toBigDecimal()
                }
            }
        }
    }
}

// JGit mit eigener InflaterCache: Androids InflaterInputStream.close() beendet einen übergebenen Inflater (anders als
// die JDK-Version). JGit gibt ihn danach in den Cache zurück, dort scheitert reset() mit „Inflater has been closed“
// (siehe src/main/java/org/eclipse/jgit/lib/InflaterCache.java). Die Original-Klasse wird deshalb aus dem JGit-Jar entfernt.
val jgitOriginal: Configuration by configurations.creating
val jgitCoreJar = jgitOriginal.incoming.artifactView { componentFilter { it.isJgitCore() } }.files

// JGit lehnt beim Empfang jedes Objekt über Integer.MAX_VALUE - 8 Bytes ab (PackParser.checkIfTooLarge), auch Dateiinhalte,
// die es nur durchreicht und nie als Array im Speicher hält: Ein Repo mit einer 4-GiB-Datei ließ sich nie klonen
// („Object too large … Max object size limit is 2147483639 bytes“). Die Grenze steht als einzige long-Konstante 2147483639 im
// Konstantenpool der Klasse; sie wird auf Long.MAX_VALUE gesetzt. Größere Bäume, Commits oder Deltas scheitern dann erst beim
// Anlegen ihres Arrays, was in der Praxis nicht vorkommt. Findet sich die Konstante nicht genau einmal (andere JGit-Version),
// bricht der Build ab, statt eine ungeprüfte Klasse auszuliefern.
val packParserClass = "org/eclipse/jgit/transport/PackParser.class"
val patchedPackParser = tasks.register("patchedPackParser") {
    val output = layout.buildDirectory.dir("patched/pack-parser")
    inputs.files(jgitCoreJar)
    outputs.dir(output)
    doLast {
        val bytes = ZipFile(jgitCoreJar.singleFile).use { zip ->
            zip.getInputStream(zip.getEntry(packParserClass)).readBytes()
        }
        val limit = byteArrayOf(5, 0, 0, 0, 0, 0x7F, -1, -1, -9)
        val unlimited = byteArrayOf(5, 0x7F, -1, -1, -1, -1, -1, -1, -1)
        val positions = (0..bytes.size - limit.size).filter { start ->
            limit.indices.all { offset -> bytes[start + offset] == limit[offset] }
        }
        check(positions.size == 1) {
            "PackParser: expected the object size limit 2147483639 exactly once, found ${positions.size} times"
        }
        unlimited.copyInto(bytes, positions.single())
        val target = output.get().file(packParserClass).asFile
        target.parentFile.mkdirs()
        target.writeBytes(bytes)
    }
}

val patchedJgit = tasks.register<Jar>("patchedJgit") {
    archiveFileName.set("jgit-patched.jar")
    destinationDirectory.set(layout.buildDirectory.dir("patched"))
    from({ jgitCoreJar.map { zipTree(it) } }) {
        exclude("org/eclipse/jgit/lib/InflaterCache.class")
        exclude(packParserClass)
        // Die Signatur gilt nur für das unveränderte Jar.
        exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA")
    }
    from(patchedPackParser)
}
configurations.configureEach {
    if (name != jgitOriginal.name) {
        exclude(group = "org.eclipse.jgit", module = "org.eclipse.jgit")
    }
}

fun ComponentIdentifier.isJgitCore(): Boolean =
    this is ModuleComponentIdentifier && group == "org.eclipse.jgit" && module == "org.eclipse.jgit"

fun ComponentIdentifier.isSlf4jApi(): Boolean =
    this is ModuleComponentIdentifier && group == "org.slf4j" && module == "slf4j-api"

// Mutationstests (PIT): ./gradlew pitest [-PpitestTargets=de.lembergmax.gitmax.domain.*] [-PpitestThreshold=90]
// PIT ändert den Bytecode der Zielklassen und lässt die Unit-Tests dagegen laufen; ein Mutant, den kein Test bemerkt, überlebt
// und zeigt eine Lücke in den Tests, die die Zeilenabdeckung nicht sieht. Der Klassenpfad ist der der Unit-Tests (App-Klassen,
// Test-Klassen, Abhängigkeiten und das android.jar mit Standardwerten).
val pitestRuntime: Configuration by configurations.creating

// Die Eintragungen des Klassenpfads der Unit-Tests, die den App-Code enthalten (AGP legt ihn je nach Version als Jar oder als Ordner ab).
fun appCodePaths(
    classpath: Set<File>
): String = classpath
    .filter { it.path.contains("runtime_app_classes_jar") || it.path.contains("compileDebugJavaWithJavac") }
    .joinToString(",") { it.absolutePath }
    .ifEmpty { throw GradleException("The unit test classpath holds no app classes") }

val pitestDefaultTargets = listOf("domain", "git", "ops", "provider", "repository", "storage")
    .joinToString(",") { "de.lembergmax.gitmax.$it.*" }

afterEvaluate {
    val unitTests = tasks.named<Test>("testDebugUnitTest")
    tasks.register<JavaExec>("pitest") {
        group = "verification"
        description = "Prüft mit Mutationstests (PIT), ob die Unit-Tests Fehler im Code bemerken."
        dependsOn(unitTests)
        mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
        classpath = pitestRuntime
        val targets = providers.gradleProperty("pitestTargets").getOrElse(pitestDefaultTargets)
        val threshold = providers.gradleProperty("pitestThreshold").getOrElse("0")
        val reportDir = layout.buildDirectory.dir("reports/pitest")
        // Sehr langsame Tests (ein Klon mit Hunderten großer Dateien dauert über eine Minute) ließen die Messung ausufern; sie
        // laufen weiter in jedem normalen Testlauf.
        val slowTests = providers.gradleProperty("pitestExcludedTests").getOrElse("de.lembergmax.gitmax.git.JgitLargeFilesTest")
        argumentProviders.add(CommandLineArgumentProvider {
            listOf(
                "--reportDir", reportDir.get().asFile.absolutePath,
                "--targetClasses", targets,
                // Mutiert wird nur der App-Code; ohne diese Angabe träfe das Muster auch die Test-Klassen im selben Paket.
                "--mutableCodePaths", appCodePaths(unitTests.get().classpath.files),
                // Alle Tests laufen mit; PIT wählt je Mutant selbst die Tests, die die Zeile berühren.
                "--targetTests", "de.lembergmax.gitmax.*",
                "--excludedTestClasses", slowTests,
                // Tests unter Robolectric laufen nicht in den Minions von PIT (eigene Klassenlader, eigene Sicherheits-Anbieter).
                "--excludedGroups", robolectricCategory,
                "--sourceDirs", file("src/main/java").absolutePath,
                "--classPath", unitTests.get().classpath.files.joinToString(",") { it.absolutePath },
                "--outputFormats", "XML,HTML",
                "--timestampedReports", "false",
                "--threads", providers.gradleProperty("pitestThreads").getOrElse("2"),
                "--mutationThreshold", threshold,
                "--jvmArgs", "-Xmx1g",
                "--failWhenNoMutations", "false"
            )
        })
    }
}

dependencies {
    pitestRuntime(libs.pitest.command.line)
    jgitOriginal(libs.jgit)
    implementation(files(patchedJgit))
    // slf4j-api kommt über slf4j-android in der neueren Version; eine zweite Kopie bricht den Dex-Schritt.
    implementation(jgitOriginal.incoming.artifactView { componentFilter { !it.isJgitCore() && !it.isSlf4jApi() } }.files)
    implementation(libs.androidx.core)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.appcompat)
    // App-Sperre: Fingerabdruck oder Bildschirmsperre über den Dialog des Systems.
    implementation(libs.androidx.biometric)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.livedata)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.work.runtime)
    // Markdown-Vorschau im Datei-Viewer: nur der Parser, gezeichnet wird mit eigenen Ansichten.
    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.strikethrough)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.task.list.items)

    implementation(libs.jgit.ssh.apache)
    // Ed25519 für MINA SSHD: die Android-Plattform bringt es nicht verlässlich mit (JDK 15+ schon, Android nicht).
    implementation(libs.eddsa)
    implementation(libs.slf4j.android)

    testImplementation(libs.junit)
    // org.json ist auf dem Android-Gerät Teil der Plattform, in JVM-Unit-Tests aber nur ein Stub
    // (mit unitTests.isReturnDefaultValues = true liefert jeder Aufruf still einen Default statt zu
    // parsen). Das legt eine echte Implementierung ausschließlich auf den Unit-Test-Klassenpfad –
    // die App selbst nutzt weiter die Plattform-Kopie.
    testImplementation(libs.json)
    // Oberfläche und Android-Hülle auf der JVM: Robolectric führt Fragmente, Dienste und Ressourcen aus.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.fragment.testing)
    testImplementation(libs.androidx.navigation.testing)
    testImplementation(libs.androidx.work.testing)
    // Die Test-Activity für FragmentScenario steht nur im Debug-Build (und damit nur in den Unit-Tests), nie im Release.
    debugImplementation(libs.androidx.fragment.testing.manifest)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
