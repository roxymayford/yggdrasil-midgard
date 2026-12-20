plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.chaquopy) apply false
}

tasks.register("ktlintCheck") {
    group = "verification"
    description = "Checks deterministic Kotlin formatting rules across source and build scripts."
    doLast {
        val violations = mutableListOf<String>()
        val kotlinFiles = fileTree(rootDir) {
            include("app/src/**/*.kt")
            include("*.kts", "app/*.kts")
            exclude("**/build/**", "**/.gradle/**")
        }
        kotlinFiles.forEach { file ->
            val raw = file.readText(Charsets.UTF_8)
            val relPath = file.relativeTo(rootDir).path
            if (raw.contains("\r\n")) {
                violations += "$relPath: CRLF line ending found; use LF."
            }
            if (raw.isNotEmpty() && !raw.endsWith("\n")) {
                violations += "$relPath: Missing trailing newline at EOF."
            }
            raw.split('\n').dropLast(1).forEachIndexed { idx, line ->
                val lineNo = idx + 1
                if (line.contains('\t')) {
                    violations += "$relPath:$lineNo: Tab indentation found; use 4 spaces."
                }
                if (line.endsWith(' ')) {
                    violations += "$relPath:$lineNo: Trailing whitespace found."
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException(
                "ktlintCheck failed with ${violations.size} violation(s):\n" +
                    violations.joinToString("\n")
            )
        }
    }
}

tasks.register("detekt") {
    group = "verification"
    description = "Checks static security and concurrency invariants in main Kotlin sources."
    doLast {
        val violations = mutableListOf<String>()
        val mainSources = fileTree(file("app/src/main/kotlin")) {
            include("**/*.kt")
        }
        val forbiddenNonNullAssert = Regex("""!!""")
        val forbiddenRawLog = Regex("""\bLog\s*\.""")
        val blockComment = Regex("""/\*[\s\S]*?\*/""")
        val lineComment = Regex("""//.*""")
        val stringLiteral = Regex(""""([^"\\]|\\.)*"""")

        mainSources.forEach { file ->
            val relPath = file.relativeTo(rootDir).path
            val sanitized = file.readText(Charsets.UTF_8)
                .replace(blockComment, "")
                .lines()
                .map { line ->
                    line.replace(lineComment, "").replace(stringLiteral, "\"\"")
                }

            sanitized.forEachIndexed { idx, line ->
                val lineNo = idx + 1
                if (line.contains("GlobalScope")) {
                    violations += "$relPath:$lineNo: Forbidden GlobalScope usage."
                }
                if (Regex("""\brunBlocking\b""").containsMatchIn(line)) {
                    violations += "$relPath:$lineNo: Forbidden runBlocking in main sources."
                }
                if (line.contains("PromiscuousVerifier")) {
                    violations += "$relPath:$lineNo: Forbidden PromiscuousVerifier usage."
                }
                if (forbiddenNonNullAssert.containsMatchIn(line)) {
                    violations += "$relPath:$lineNo: Forbidden !! non-null assertion."
                }
                val isSafeLogger = file.name == "SafeLogger.kt"
                if (!isSafeLogger && (line.contains("android.util.Log") || forbiddenRawLog.containsMatchIn(line))) {
                    violations += "$relPath:$lineNo: Raw android.util.Log call; use SafeLogger instead."
                }
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "detekt failed with ${violations.size} violation(s):\n" +
                    violations.joinToString("\n")
            )
        }
    }
}
