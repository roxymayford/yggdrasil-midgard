package com.roxymayford.roxterm.midgard.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.roxymayford.roxterm.midgard.kernel.KernelAssistResponse

/**
 * Satu rekomendasi pelengkapan kode (*autocomplete*) pada editor notebook Midgard.
 */
@Immutable
data class CodeAssistSuggestion(
    val label: String,
    val insertText: String,
    val kind: String,
    val detail: String = "",
    val replaceStart: Int,
    val replaceEnd: Int,
    val cursorBack: Int = 0
)

/**
 * Satu parameter pada header signature panggilan fungsi Python.
 */
@Immutable
data class ParamGuideItem(
    val name: String,
    val defaultValue: String? = null,
    val isActive: Boolean = false
)

/**
 * Panduan signature fungsi dan parameter aktif bergaya Colab/Jupyter.
 */
@Immutable
data class SignatureGuide(
    val callableName: String,
    val signature: String,
    val summary: String,
    val parameters: List<ParamGuideItem>,
    val activeParamName: String? = null,
    val replaceStart: Int,
    val replaceEnd: Int
)

/**
 * Gabungan hasil autocomplete & parameter guide untuk sel kode yang sedang fokus.
 */
@Immutable
data class CodeAssistState(
    val suggestions: List<CodeAssistSuggestion> = emptyList(),
    val signature: SignatureGuide? = null,
    val source: String = "static"
)

private data class CuratedEntry(
    val name: String,
    val kind: String,
    val detail: String = ""
)

private data class SignatureSpec(
    val canonicalName: String,
    val summary: String,
    val params: List<Pair<String, String?>>
)

private data class CallContext(
    val callableName: String,
    val commaCount: Int,
    val argSlice: String,
    val lastArgStart: Int
)

/**
 * Mesin analisis statis instan (0 ms, 100% offline) serta penggabung hasil live introspeksi
 * kernel Python untuk fitur autocomplete (`sklearn`, `sns`, `pd`, `np`, `plt`, `scipy`) dan
 * panduan parameter inline bergaya Colab/Jupyter.
 */
object PythonCodeAssistEngine {

    private const val MAX_SUGGESTIONS = 30

    private val fromImportRegex = Regex(
        """^\s*from\s+([A-Za-z_][\w.]*)\s+import\s+(?:\(\s*)?(?:.*,\s*)?([A-Za-z_]\w*)?$"""
    )
    private val fromModuleDotRegex = Regex(
        """^\s*from\s+([A-Za-z_][\w.]*)\.([A-Za-z_]\w*)?$"""
    )
    private val importRegex = Regex(
        """^\s*import\s+(?:.*,\s*)?([A-Za-z_][\w.]*)?$"""
    )
    private val dotAttrRegex = Regex("""([A-Za-z_][\w]*(?:\.[A-Za-z_]\w*)*)\.([A-Za-z_]\w*)?$""")
    private val identTailRegex = Regex("""(?<![.\w])([A-Za-z_]\w*)$""")
    private val callableBeforeParenRegex = Regex("""([A-Za-z_][\w]*(?:\.[A-Za-z_]\w*)*)\s*$""")
    private val paramKwPrefixRegex = Regex("""^\s*([A-Za-z_]\w*)?$""")
    private val paramAssignedRegex = Regex("""^\s*([A-Za-z_]\w*)\s*=""")
    private val defOrClassRegex = Regex("""^\s*(?:def|class)\s+([A-Za-z_]\w*)""")
    private val assignRegex = Regex("""^\s*([A-Za-z_]\w*)\s*=\s*(.+)$""")

    private val defaultAliases = mapOf(
        "np" to "numpy",
        "pd" to "pandas",
        "sns" to "seaborn",
        "plt" to "matplotlib.pyplot",
        "sp" to "scipy",
        "stats" to "scipy.stats"
    )

    private val topPackages = listOf(
        CuratedEntry("numpy", "mod", "Komputasi array & numerik"),
        CuratedEntry("pandas", "mod", "Analisis DataFrame & CSV"),
        CuratedEntry("scipy", "mod", "Statistik & optimasi ilmiah"),
        CuratedEntry("sklearn", "mod", "Scikit-learn machine learning"),
        CuratedEntry("matplotlib", "mod", "Plotting grafik 2D"),
        CuratedEntry("seaborn", "mod", "Visualisasi statistik (offline patch)"),
        CuratedEntry("midgard", "mod", "Dataset lokal offline Midgard"),
        CuratedEntry("math", "mod", "Fungsi matematika standar"),
        CuratedEntry("json", "mod", "Parser & serializer JSON"),
        CuratedEntry("re", "mod", "Regular expression"),
        CuratedEntry("datetime", "mod", "Tanggal & waktu"),
        CuratedEntry("pathlib", "mod", "Manipulasi path berkas"),
        CuratedEntry("collections", "mod", "Counter, defaultdict, deque"),
        CuratedEntry("itertools", "mod", "Kombinatorik & iterator"),
        CuratedEntry("statistics", "mod", "Statistik deskriptif dasar"),
        CuratedEntry("random", "mod", "Bilangan acak standar"),
        CuratedEntry("os", "mod", "Sistem berkas lokal")
    )

    private val moduleMembers: Map<String, List<CuratedEntry>> = buildModuleMembersCatalog()
    private val dataFrameEntries: List<CuratedEntry> = listOf(
        CuratedEntry("head", "fn", "Ambil n baris pertama"),
        CuratedEntry("tail", "fn", "Ambil n baris terakhir"),
        CuratedEntry("info", "fn", "Ringkasan tipe & non-null"),
        CuratedEntry("describe", "fn", "Statistik ringkas kolom numerik"),
        CuratedEntry("shape", "var", "Tuple (baris, kolom)"),
        CuratedEntry("columns", "var", "Daftar nama kolom"),
        CuratedEntry("dtypes", "var", "Tipe data per kolom"),
        CuratedEntry("isna", "fn", "Deteksi nilai kosong"),
        CuratedEntry("dropna", "fn", "Buang baris/kolom bernilai NaN"),
        CuratedEntry("fillna", "fn", "Isi nilai NaN"),
        CuratedEntry("groupby", "fn", "Agregasi kelompok kolom"),
        CuratedEntry("sort_values", "fn", "Urutkan berdasarkan kolom"),
        CuratedEntry("drop", "fn", "Hapus baris atau kolom"),
        CuratedEntry("rename", "fn", "Ubah nama kolom/indeks"),
        CuratedEntry("merge", "fn", "Gabung DataFrame gaya SQL"),
        CuratedEntry("value_counts", "fn", "Frekuensi nilai unik"),
        CuratedEntry("corr", "fn", "Matriks korelasi numerik"),
        CuratedEntry("apply", "fn", "Terapkan fungsi per baris/kolom"),
        CuratedEntry("to_csv", "fn", "Simpan ke berkas CSV lokal"),
        CuratedEntry("loc", "var", "Akses berbasis label"),
        CuratedEntry("iloc", "var", "Akses berbasis posisi integer"),
        CuratedEntry("plot", "fn", "Plot cepat Matplotlib dari DataFrame")
    )

    private val signatureCatalog: Map<String, SignatureSpec> = buildSignatureCatalog()

    fun analyze(
        code: String,
        cursor: Int,
        notebookCellsCode: List<String> = emptyList()
    ): CodeAssistState {
        val clampedCursor = cursor.coerceIn(0, code.length)
        val before = code.substring(0, clampedCursor)
        val currentLine = before.substringAfterLast('\n')
        val nextChar = if (clampedCursor < code.length) code.substring(clampedCursor, clampedCursor + 1) else ""
        val parsed = extractCellMetadata(notebookCellsCode + code)

        val fromMatch = fromImportRegex.matchEntire(currentLine)
        if (fromMatch != null) {
            val modPath = fromMatch.groupValues[1]
            val partial = fromMatch.groupValues[2]
            val replaceStart = clampedCursor - partial.length
            val entries = moduleMembers[modPath].orEmpty()
                .filter { it.name.startsWith(partial) }
                .take(MAX_SUGGESTIONS)
                .map {
                    toSuggestion(
                        it,
                        replaceStart,
                        clampedCursor,
                        nextChar = nextChar,
                        allowCallParens = false
                    )
                }
            return CodeAssistState(suggestions = entries, signature = null, source = "static")
        }

        val fromDotMatch = fromModuleDotRegex.matchEntire(currentLine)
        if (fromDotMatch != null) {
            val parentMod = fromDotMatch.groupValues[1]
            val partial = fromDotMatch.groupValues[2]
            val replaceStart = clampedCursor - partial.length
            val entries = moduleMembers[parentMod].orEmpty()
                .filter { it.kind == "mod" && it.name.startsWith(partial) }
                .take(MAX_SUGGESTIONS)
                .map {
                    toSuggestion(
                        it,
                        replaceStart,
                        clampedCursor,
                        nextChar = nextChar,
                        allowCallParens = false
                    )
                }
            return CodeAssistState(suggestions = entries, signature = null, source = "static")
        }

        val importMatch = importRegex.matchEntire(currentLine)
        if (importMatch != null) {
            val rawMod = importMatch.groupValues[1]
            val suggestions = if ('.' in rawMod) {
                val parent = rawMod.substringBeforeLast('.')
                val partial = rawMod.substringAfterLast('.')
                val replaceStart = clampedCursor - partial.length
                moduleMembers[parent].orEmpty()
                    .filter { it.kind == "mod" && it.name.startsWith(partial) }
                    .take(MAX_SUGGESTIONS)
                    .map {
                        toSuggestion(
                            it,
                            replaceStart,
                            clampedCursor,
                            nextChar = nextChar,
                            allowCallParens = false
                        )
                    }
            } else {
                val replaceStart = clampedCursor - rawMod.length
                topPackages
                    .filter { it.name.startsWith(rawMod) }
                    .take(MAX_SUGGESTIONS)
                    .map {
                        toSuggestion(
                            it,
                            replaceStart,
                            clampedCursor,
                            nextChar = nextChar,
                            allowCallParens = false
                        )
                    }
            }
            return CodeAssistState(suggestions = suggestions, signature = null, source = "static")
        }

        val callCtx = scanCallContext(code, clampedCursor)
        val signatureGuide = callCtx?.let { ctx ->
            buildSignatureGuide(ctx = ctx, cursor = clampedCursor, parsed = parsed)
        }

        val dotMatch = dotAttrRegex.find(before)
        if (dotMatch != null) {
            val expr = dotMatch.groupValues[1]
            val partial = dotMatch.groupValues[2]
            val replaceStart = clampedCursor - partial.length
            val entries = resolveStaticDotMembers(expr = expr, partial = partial, parsed = parsed)
                .take(MAX_SUGGESTIONS)
                .map { toSuggestion(it, replaceStart, clampedCursor, nextChar = nextChar) }
            return CodeAssistState(
                suggestions = entries,
                signature = signatureGuide,
                source = "static"
            )
        }

        val collected = mutableListOf<CodeAssistSuggestion>()
        var replaceStart = clampedCursor
        if (callCtx != null && signatureGuide != null) {
            val kwPrefixMatch = paramKwPrefixRegex.matchEntire(callCtx.argSlice)
            if (kwPrefixMatch != null) {
                val kwPartial = kwPrefixMatch.groupValues[1]
                replaceStart = clampedCursor - kwPartial.length
                for (param in signatureGuide.parameters) {
                    val clean = param.name.trimStart('*')
                    if (!param.name.startsWith("*") && clean.startsWith(kwPartial)) {
                        val detail = param.defaultValue?.let { "default=$it" } ?: "required"
                        collected.add(
                            CodeAssistSuggestion(
                                label = "$clean=",
                                insertText = "$clean=",
                                kind = "param",
                                detail = detail,
                                replaceStart = replaceStart,
                                replaceEnd = clampedCursor,
                                cursorBack = 0
                            )
                        )
                    }
                }
            }
        }

        val identMatch = identTailRegex.find(before)
        if (identMatch != null) {
            val partial = identMatch.groupValues[1]
            val identReplaceStart = clampedCursor - partial.length
            if (collected.isEmpty()) {
                replaceStart = identReplaceStart
            }
            val seen = collected.mapTo(mutableSetOf()) { it.label }

            for (name in parsed.definedSymbols) {
                if (name !in seen && name.startsWith(partial)) {
                    seen.add(name)
                    val kind = parsed.symbolKinds[name] ?: "var"
                    collected.add(
                        toSuggestion(
                            CuratedEntry(name, kind, parsed.aliases[name] ?: ""),
                            replaceStart = identReplaceStart,
                            replaceEnd = clampedCursor,
                            nextChar = nextChar
                        )
                    )
                }
            }
            for ((canonical, sigSpec) in signatureCatalog) {
                val shortName = canonical.substringAfterLast('.')
                if ('.' !in canonical || canonical.startsWith("sklearn.")) {
                    if (shortName !in seen && shortName.startsWith(partial)) {
                        seen.add(shortName)
                        collected.add(
                            toSuggestion(
                                CuratedEntry(shortName, "fn", sigSpec.summary),
                                replaceStart = identReplaceStart,
                                replaceEnd = clampedCursor,
                                nextChar = nextChar
                            )
                        )
                    }
                }
            }
            for (pkg in topPackages) {
                if (pkg.name !in seen && pkg.name.startsWith(partial)) {
                    seen.add(pkg.name)
                    collected.add(
                        toSuggestion(pkg, identReplaceStart, clampedCursor, nextChar = nextChar)
                    )
                }
            }
        }

        return CodeAssistState(
            suggestions = collected.take(MAX_SUGGESTIONS),
            signature = signatureGuide,
            source = "static"
        )
    }

    /**
     * Menggabungkan hasil statis instan dengan respons introspeksi live dari `:midgard_kernel`.
     * Kolom DataFrame live dan `inspect.signature` nyata diprioritaskan ketika tersedia.
     */
    fun mergeWithKernelResponse(
        staticState: CodeAssistState,
        kernelResponse: KernelAssistResponse,
        code: String,
        cursor: Int
    ): CodeAssistState {
        val clampedCursor = cursor.coerceIn(0, code.length)
        val replaceStart = kernelResponse.replaceStart.coerceIn(0, clampedCursor)
        val replaceEnd = kernelResponse.replaceEnd.coerceIn(replaceStart, clampedCursor)

        val liveSuggestions = kernelResponse.items.map { item ->
            CodeAssistSuggestion(
                label = item.label,
                insertText = item.insertText,
                kind = item.kind,
                detail = item.detail,
                replaceStart = replaceStart,
                replaceEnd = replaceEnd,
                cursorBack = item.cursorBack
            )
        }

        val mergedSuggestions = if (liveSuggestions.isNotEmpty()) {
            val seen = liveSuggestions.mapTo(mutableSetOf()) { it.label }
            val extraStatic = staticState.suggestions.filter { it.label !in seen }
            (liveSuggestions + extraStatic).take(MAX_SUGGESTIONS)
        } else {
            staticState.suggestions
        }

        val mergedSignature = kernelResponse.signature?.let { liveSig ->
            val fallbackReplaceStart = staticState.signature?.replaceStart ?: replaceStart
            val params = liveSig.parameters.map { name ->
                ParamGuideItem(
                    name = name,
                    defaultValue = liveSig.paramDefaults[name],
                    isActive = name == liveSig.activeParamName
                )
            }
            SignatureGuide(
                callableName = liveSig.callableName,
                signature = liveSig.signature,
                summary = liveSig.summary,
                parameters = params,
                activeParamName = liveSig.activeParamName,
                replaceStart = fallbackReplaceStart.coerceIn(0, clampedCursor),
                replaceEnd = clampedCursor
            )
        } ?: staticState.signature

        return CodeAssistState(
            suggestions = mergedSuggestions,
            signature = mergedSignature,
            source = if (liveSuggestions.isNotEmpty() || kernelResponse.signature != null) "kernel+static" else staticState.source
        )
    }

    /**
     * Menyisipkan saran terpilih ke [TextFieldValue] dengan aman dan memosisikan kursor di dalam `()` bila callable.
     */
    fun applySuggestion(
        value: TextFieldValue,
        suggestion: CodeAssistSuggestion
    ): TextFieldValue {
        val text = value.text
        val start = suggestion.replaceStart.coerceIn(0, text.length)
        val end = suggestion.replaceEnd.coerceIn(start, text.length)
        val trailing = text.substring(end)

        var insertion = suggestion.insertText
        var back = suggestion.cursorBack.coerceIn(0, insertion.length)
        if (insertion.endsWith("()") && back == 1 && trailing.startsWith("(")) {
            insertion = insertion.removeSuffix("()")
            back = 0
        }

        val updatedText = text.substring(0, start) + insertion + trailing
        val nextCursor = (start + insertion.length - back).coerceIn(0, updatedText.length)
        return TextFieldValue(
            text = updatedText,
            selection = TextRange(nextCursor)
        )
    }

    /**
     * Menyisipkan potongan argumen `param=` dari baris panduan parameter.
     */
    fun applyParameterChip(
        value: TextFieldValue,
        paramName: String,
        replaceStart: Int,
        replaceEnd: Int
    ): TextFieldValue {
        val cleanName = paramName.trimStart('*')
        val suggestion = CodeAssistSuggestion(
            label = "$cleanName=",
            insertText = "$cleanName=",
            kind = "param",
            replaceStart = replaceStart,
            replaceEnd = replaceEnd,
            cursorBack = 0
        )
        return applySuggestion(value, suggestion)
    }

    private fun toSuggestion(
        entry: CuratedEntry,
        replaceStart: Int,
        replaceEnd: Int,
        nextChar: String,
        allowCallParens: Boolean = true
    ): CodeAssistSuggestion {
        val isCallable = entry.kind == "fn" || entry.kind == "cls"
        val insertText = if (allowCallParens && isCallable && nextChar != "(") {
            "${entry.name}()"
        } else {
            entry.name
        }
        val cursorBack = if (allowCallParens && isCallable && nextChar != "(") 1 else 0
        return CodeAssistSuggestion(
            label = entry.name,
            insertText = insertText,
            kind = entry.kind,
            detail = entry.detail,
            replaceStart = replaceStart,
            replaceEnd = replaceEnd,
            cursorBack = cursorBack
        )
    }

    private fun resolveStaticDotMembers(
        expr: String,
        partial: String,
        parsed: ParsedCellMeta
    ): List<CuratedEntry> {
        val resolvedExpr = resolveExpressionPath(expr, parsed)
        val directMembers = moduleMembers[resolvedExpr]
        if (directMembers != null) {
            return directMembers.filter { it.name.startsWith(partial) }
        }
        val lowerHead = expr.substringBefore('.').lowercase()
        if (lowerHead in parsed.dataFrameVars ||
            lowerHead in setOf("df", "data", "train", "test", "iris", "tips", "penguins")
        ) {
            return dataFrameEntries.filter { it.name.startsWith(partial) }
        }
        if (lowerHead in parsed.estimatorVars || lowerHead in setOf("model", "clf", "reg", "scaler", "pca", "pipe")) {
            return listOf(
                CuratedEntry("fit", "fn", "Latih estimator pada data"),
                CuratedEntry("predict", "fn", "Prediksi target"),
                CuratedEntry("predict_proba", "fn", "Probabilitas prediksi kelas"),
                CuratedEntry("transform", "fn", "Transformasi fitur"),
                CuratedEntry("fit_transform", "fn", "Fit lalu transformasi"),
                CuratedEntry("score", "fn", "Hitung skor evaluasi")
            ).filter { it.name.startsWith(partial) }
        }
        return emptyList()
    }

    private fun buildSignatureGuide(
        ctx: CallContext,
        cursor: Int,
        parsed: ParsedCellMeta
    ): SignatureGuide? {
        val resolvedExpr = resolveExpressionPath(ctx.callableName, parsed)
        val spec = signatureCatalog[resolvedExpr]
            ?: signatureCatalog[ctx.callableName]
            ?: signatureCatalog[ctx.callableName.substringAfterLast('.')]
            ?: resolveMethodSignature(ctx.callableName, parsed)
            ?: return null

        val explicitKw = paramAssignedRegex.find(ctx.argSlice)?.groupValues?.getOrNull(1)
        val kwPrefix = paramKwPrefixRegex.matchEntire(ctx.argSlice)?.groupValues?.getOrNull(1).orEmpty()
        val activeName = when {
            explicitKw != null && spec.params.any { it.first.trimStart('*') == explicitKw } -> explicitKw
            spec.params.isNotEmpty() -> {
                val idx = ctx.commaCount.coerceIn(0, spec.params.lastIndex)
                spec.params[idx].first
            }
            else -> null
        }

        val sigText = spec.params.joinToString(prefix = "(", postfix = ")", separator = ", ") { (name, def) ->
            if (def != null) "$name=$def" else name
        }
        val items = spec.params.map { (name, def) ->
            ParamGuideItem(
                name = name,
                defaultValue = def,
                isActive = name == activeName || name.trimStart('*') == activeName
            )
        }
        val chipReplaceStart = (cursor - kwPrefix.length).coerceAtLeast(ctx.lastArgStart)
        return SignatureGuide(
            callableName = ctx.callableName,
            signature = sigText,
            summary = spec.summary,
            parameters = items,
            activeParamName = activeName,
            replaceStart = chipReplaceStart,
            replaceEnd = cursor
        )
    }

    private fun resolveMethodSignature(callableExpr: String, parsed: ParsedCellMeta): SignatureSpec? {
        if ('.' !in callableExpr) return null
        val receiver = callableExpr.substringBeforeLast('.')
        val method = callableExpr.substringAfterLast('.')
        val lowerReceiver = receiver.substringBefore('.').lowercase()
        if (lowerReceiver in parsed.dataFrameVars ||
            lowerReceiver in setOf("df", "data", "train", "test", "iris", "tips", "penguins")
        ) {
            return signatureCatalog["df.$method"]
        }
        if (lowerReceiver in parsed.estimatorVars ||
            lowerReceiver in setOf("model", "clf", "reg", "scaler", "pca", "pipe")
        ) {
            return signatureCatalog["model.$method"]
        }
        return null
    }

    private fun resolveExpressionPath(expr: String, parsed: ParsedCellMeta): String {
        val parts = expr.split('.')
        val head = parts.firstOrNull().orEmpty()
        val mappedHead = parsed.aliases[head] ?: defaultAliases[head]
        return if (mappedHead != null) {
            if (parts.size == 1) mappedHead else "$mappedHead.${parts.drop(1).joinToString(".")}"
        } else {
            expr
        }
    }

    private data class ParsedCellMeta(
        val aliases: Map<String, String>,
        val definedSymbols: Set<String>,
        val symbolKinds: Map<String, String>,
        val dataFrameVars: Set<String>,
        val estimatorVars: Set<String>
    )

    private fun extractCellMetadata(cells: List<String>): ParsedCellMeta {
        val aliases = mutableMapOf<String, String>()
        val defined = linkedSetOf<String>()
        val kinds = mutableMapOf<String, String>()
        val dfVars = mutableSetOf<String>()
        val estVars = mutableSetOf<String>()

        for (cellCode in cells) {
            for (rawLine in cellCode.lines()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                if (trimmed.startsWith("import ")) {
                    val body = trimmed.removePrefix("import ").substringBefore('#')
                    for (part in body.split(',')) {
                        val item = part.trim()
                        if (item.isEmpty()) continue
                        if (" as " in item) {
                            val mod = item.substringBefore(" as ").trim()
                            val alias = item.substringAfter(" as ").trim()
                            if (alias.isNotEmpty()) {
                                aliases[alias] = mod
                                defined.add(alias)
                                kinds[alias] = "mod"
                            }
                        } else {
                            val root = item.substringBefore('.').trim()
                            if (root.isNotEmpty()) {
                                aliases[root] = root
                                defined.add(root)
                                kinds[root] = "mod"
                            }
                        }
                    }
                } else if (trimmed.startsWith("from ") && " import " in trimmed) {
                    val mod = trimmed.removePrefix("from ").substringBefore(" import ").trim()
                    val body = trimmed.substringAfter(" import ").substringBefore('#')
                        .trim().removePrefix("(").removeSuffix(")")
                    for (part in body.split(',')) {
                        val item = part.trim()
                        if (item.isEmpty() || item == "*") continue
                        val orig = item.substringBefore(" as ").trim()
                        val localName = if (" as " in item) item.substringAfter(" as ").trim() else orig
                        if (localName.isNotEmpty()) {
                            aliases[localName] = "$mod.$orig"
                            defined.add(localName)
                            kinds[localName] = if (orig.firstOrNull()?.isUpperCase() == true) "cls" else "fn"
                        }
                    }
                } else {
                    defOrClassRegex.find(trimmed)?.let { m ->
                        val sym = m.groupValues[1]
                        defined.add(sym)
                        kinds[sym] = if (trimmed.startsWith("class ")) "cls" else "fn"
                    }
                    assignRegex.find(trimmed)?.let { m ->
                        val varName = m.groupValues[1]
                        val rhs = m.groupValues[2]
                        defined.add(varName)
                        kinds.putIfAbsent(varName, "var")
                        if ("read_csv" in rhs || "DataFrame" in rhs || "load_dataset" in rhs) {
                            dfVars.add(varName.lowercase())
                        }
                        if ("Classifier" in rhs || "Regressor" in rhs || "Scaler" in rhs ||
                            "KMeans" in rhs || "PCA" in rhs || "Regression" in rhs
                        ) {
                            estVars.add(varName.lowercase())
                        }
                    }
                }
            }
        }
        return ParsedCellMeta(aliases, defined, kinds, dfVars, estVars)
    }

    private fun scanCallContext(code: String, cursor: Int): CallContext? {
        data class BracketFrame(
            val ch: Char,
            val openPos: Int,
            var commas: Int,
            var lastArgStart: Int
        )

        val stack = ArrayDeque<BracketFrame>()
        val limit = cursor.coerceIn(0, code.length)
        var i = 0
        var inSingle = false
        var inDouble = false
        var inTripleSingle = false
        var inTripleDouble = false
        var inComment = false

        while (i < limit) {
            val ch = code[i]
            when {
                inComment -> {
                    if (ch == '\n') inComment = false
                    i++
                }
                inTripleSingle -> {
                    if (code.startsWith("'''", i)) {
                        inTripleSingle = false
                        i += 3
                    } else {
                        i++
                    }
                }
                inTripleDouble -> {
                    if (code.startsWith("\"\"\"", i)) {
                        inTripleDouble = false
                        i += 3
                    } else {
                        i++
                    }
                }
                inSingle -> {
                    when (ch) {
                        '\\' -> i += 2
                        '\'' -> {
                            inSingle = false
                            i++
                        }
                        else -> i++
                    }
                }
                inDouble -> {
                    when (ch) {
                        '\\' -> i += 2
                        '"' -> {
                            inDouble = false
                            i++
                        }
                        else -> i++
                    }
                }
                ch == '#' -> {
                    inComment = true
                    i++
                }
                code.startsWith("'''", i) -> {
                    inTripleSingle = true
                    i += 3
                }
                code.startsWith("\"\"\"", i) -> {
                    inTripleDouble = true
                    i += 3
                }
                ch == '\'' -> {
                    inSingle = true
                    i++
                }
                ch == '"' -> {
                    inDouble = true
                    i++
                }
                ch == '(' || ch == '[' || ch == '{' -> {
                    stack.addLast(BracketFrame(ch, i, 0, i + 1))
                    i++
                }
                ch == ')' || ch == ']' || ch == '}' -> {
                    val top = stack.lastOrNull()
                    val expected = when (top?.ch) {
                        '(' -> ')'
                        '[' -> ']'
                        '{' -> '}'
                        else -> null
                    }
                    if (top != null && ch == expected) {
                        stack.removeLast()
                    }
                    i++
                }
                ch == ',' -> {
                    val top = stack.lastOrNull()
                    if (top != null) {
                        top.commas++
                        top.lastArgStart = i + 1
                    }
                    i++
                }
                else -> i++
            }
        }

        if (inSingle || inDouble || inTripleSingle || inTripleDouble || inComment) {
            return null
        }
        val top = stack.lastOrNull() ?: return null
        if (top.ch != '(') return null

        val prefixBeforeParen = code.substring(0, top.openPos)
        val callableMatch = callableBeforeParenRegex.find(prefixBeforeParen) ?: return null
        val beforeCallable = prefixBeforeParen.substring(0, callableMatch.range.first).trimEnd()
        if (beforeCallable.endsWith("def") || beforeCallable.endsWith("class")) {
            return null
        }
        return CallContext(
            callableName = callableMatch.groupValues[1],
            commaCount = top.commas,
            argSlice = code.substring(top.lastArgStart, limit),
            lastArgStart = top.lastArgStart
        )
    }

    private fun buildModuleMembersCatalog(): Map<String, List<CuratedEntry>> {
        val sklearnSubmodules = listOf(
            "base", "cluster", "compose", "datasets", "decomposition", "ensemble",
            "feature_extraction", "feature_selection", "impute", "linear_model",
            "metrics", "model_selection", "naive_bayes", "neighbors", "pipeline",
            "preprocessing", "svm", "tree", "utils"
        ).map { CuratedEntry(it, "mod", "sklearn.$it") }

        return mapOf(
            "sklearn" to sklearnSubmodules,
            "sklearn.preprocessing" to listOf(
                CuratedEntry("StandardScaler", "cls", "Standardisasi z-score fitur"),
                CuratedEntry("MinMaxScaler", "cls", "Skalakan fitur ke rentang [0, 1]"),
                CuratedEntry("RobustScaler", "cls", "Skalasi tahan outlier (IQR)"),
                CuratedEntry("LabelEncoder", "cls", "Encode label target ke integer"),
                CuratedEntry("OneHotEncoder", "cls", "One-hot encoding fitur kategorik"),
                CuratedEntry("OrdinalEncoder", "cls", "Encoding kategorik ordinal"),
                CuratedEntry("PolynomialFeatures", "cls", "Bangun fitur polinomial"),
                CuratedEntry("Normalizer", "cls", "Normalisasi baris ke norm L1/L2")
            ),
            "sklearn.model_selection" to listOf(
                CuratedEntry("train_test_split", "fn", "Pisahkan data latih dan uji"),
                CuratedEntry("cross_val_score", "fn", "Evaluasi skor validasi silang"),
                CuratedEntry("KFold", "cls", "K-Folds cross-validator"),
                CuratedEntry("StratifiedKFold", "cls", "Stratified K-Folds untuk klasifikasi"),
                CuratedEntry("GridSearchCV", "cls", "Pencarian hyperparameter grid"),
                CuratedEntry("RandomizedSearchCV", "cls", "Pencarian hyperparameter acak")
            ),
            "sklearn.metrics" to listOf(
                CuratedEntry("accuracy_score", "fn", "Akurasi klasifikasi"),
                CuratedEntry("classification_report", "fn", "Ringkasan precision/recall/F1"),
                CuratedEntry("confusion_matrix", "fn", "Matriks konfusi prediksi"),
                CuratedEntry("f1_score", "fn", "Skor harmonik F1"),
                CuratedEntry("precision_score", "fn", "Skor presisi klasifikasi"),
                CuratedEntry("recall_score", "fn", "Skor recall / sensitivity"),
                CuratedEntry("roc_auc_score", "fn", "Area Under ROC Curve"),
                CuratedEntry("mean_squared_error", "fn", "Mean Squared Error regresi"),
                CuratedEntry("mean_absolute_error", "fn", "Mean Absolute Error regresi"),
                CuratedEntry("r2_score", "fn", "Koefisien determinasi R²")
            ),
            "sklearn.ensemble" to listOf(
                CuratedEntry("RandomForestClassifier", "cls", "Random forest untuk klasifikasi"),
                CuratedEntry("RandomForestRegressor", "cls", "Random forest untuk regresi"),
                CuratedEntry("GradientBoostingClassifier", "cls", "Gradient boosting klasifikasi"),
                CuratedEntry("GradientBoostingRegressor", "cls", "Gradient boosting regresi"),
                CuratedEntry("ExtraTreesClassifier", "cls", "Extremely randomized trees")
            ),
            "sklearn.linear_model" to listOf(
                CuratedEntry("LinearRegression", "cls", "Regresi linier OLS"),
                CuratedEntry("LogisticRegression", "cls", "Klasifikasi regresi logistik"),
                CuratedEntry("Ridge", "cls", "Regresi linier regularisasi L2"),
                CuratedEntry("Lasso", "cls", "Regresi linier regularisasi L1"),
                CuratedEntry("SGDClassifier", "cls", "Klasifier linear Stochastic Gradient Descent")
            ),
            "sklearn.tree" to listOf(
                CuratedEntry("DecisionTreeClassifier", "cls", "Pohon keputusan klasifikasi"),
                CuratedEntry("DecisionTreeRegressor", "cls", "Pohon keputusan regresi"),
                CuratedEntry("plot_tree", "fn", "Visualisasi pohon keputusan")
            ),
            "sklearn.neighbors" to listOf(
                CuratedEntry("KNeighborsClassifier", "cls", "K-Nearest Neighbors klasifikasi"),
                CuratedEntry("KNeighborsRegressor", "cls", "K-Nearest Neighbors regresi")
            ),
            "sklearn.svm" to listOf(
                CuratedEntry("SVC", "cls", "Support Vector Classification"),
                CuratedEntry("SVR", "cls", "Support Vector Regression"),
                CuratedEntry("LinearSVC", "cls", "Linear Support Vector Classification")
            ),
            "sklearn.cluster" to listOf(
                CuratedEntry("KMeans", "cls", "K-Means clustering"),
                CuratedEntry("DBSCAN", "cls", "Density-based spatial clustering"),
                CuratedEntry("AgglomerativeClustering", "cls", "Hierarchical clustering")
            ),
            "sklearn.decomposition" to listOf(
                CuratedEntry("PCA", "cls", "Principal Component Analysis"),
                CuratedEntry("TruncatedSVD", "cls", "Dimensionality reduction LSA/SVD")
            ),
            "sklearn.pipeline" to listOf(
                CuratedEntry("Pipeline", "cls", "Rantai transformasi & estimator"),
                CuratedEntry("make_pipeline", "fn", "Buat Pipeline otomatis")
            ),
            "sklearn.impute" to listOf(
                CuratedEntry("SimpleImputer", "cls", "Imputasi nilai hilang univariat"),
                CuratedEntry("KNNImputer", "cls", "Imputasi nilai hilang berbasis k-NN")
            ),
            "sklearn.compose" to listOf(
                CuratedEntry("ColumnTransformer", "cls", "Transformasi berbeda per kolom"),
                CuratedEntry("make_column_transformer", "fn", "Helper ColumnTransformer")
            ),
            "sklearn.naive_bayes" to listOf(
                CuratedEntry("GaussianNB", "cls", "Gaussian Naive Bayes"),
                CuratedEntry("MultinomialNB", "cls", "Multinomial Naive Bayes")
            ),
            "sklearn.datasets" to listOf(
                CuratedEntry("load_iris", "fn", "Dataset bunga Iris"),
                CuratedEntry("load_wine", "fn", "Dataset klasifikasi Wine"),
                CuratedEntry("load_breast_cancer", "fn", "Dataset Breast Cancer Wisconsin"),
                CuratedEntry("make_classification", "fn", "Generator dataset klasifikasi sintetis"),
                CuratedEntry("make_regression", "fn", "Generator dataset regresi sintetis")
            ),
            "seaborn" to listOf(
                CuratedEntry("scatterplot", "fn", "Plot titik sebar 2D"),
                CuratedEntry("lineplot", "fn", "Plot garis dengan interval"),
                CuratedEntry("histplot", "fn", "Histogram distribusi & KDE"),
                CuratedEntry("boxplot", "fn", "Diagram kotak-garis kuartil"),
                CuratedEntry("barplot", "fn", "Diagram batang rata-rata & CI"),
                CuratedEntry("countplot", "fn", "Frekuensi kategori bar"),
                CuratedEntry("violinplot", "fn", "Distribusi kepadatan violin"),
                CuratedEntry("heatmap", "fn", "Peta panas matriks numerik"),
                CuratedEntry("pairplot", "fn", "Pasangan scatter antar kolom"),
                CuratedEntry("regplot", "fn", "Scatter + garis regresi linier"),
                CuratedEntry("kdeplot", "fn", "Kernel Density Estimate plot"),
                CuratedEntry("jointplot", "fn", "Plot bivariat + marginal"),
                CuratedEntry("load_dataset", "fn", "Muat dataset offline Midgard"),
                CuratedEntry("set_theme", "fn", "Atur gaya visual seaborn"),
                CuratedEntry("set_style", "fn", "Atur tema grid seaborn")
            ),
            "pandas" to listOf(
                CuratedEntry("read_csv", "fn", "Baca file CSV menjadi DataFrame"),
                CuratedEntry("DataFrame", "cls", "Buat tabel DataFrame baru"),
                CuratedEntry("Series", "cls", "Buat array 1D berlabel"),
                CuratedEntry("merge", "fn", "Gabung DataFrame berdasarkan kunci"),
                CuratedEntry("concat", "fn", "Rangkai beberapa DataFrame/Series"),
                CuratedEntry("to_datetime", "fn", "Konversi ke tipe tanggal/waktu"),
                CuratedEntry("to_numeric", "fn", "Konversi string ke numerik"),
                CuratedEntry("pivot_table", "fn", "Tabel pivot agregasi"),
                CuratedEntry("crosstab", "fn", "Tabulasi silang frekuensi"),
                CuratedEntry("cut", "fn", "Bagi nilai numerik ke bin interval"),
                CuratedEntry("isna", "fn", "Deteksi nilai NaN/None")
            ),
            "numpy" to listOf(
                CuratedEntry("array", "fn", "Buat ndarray dari sequence"),
                CuratedEntry("arange", "fn", "Deret angka berjarak tetap"),
                CuratedEntry("linspace", "fn", "Sampel merata antara start-stop"),
                CuratedEntry("zeros", "fn", "Array berisi nol"),
                CuratedEntry("ones", "fn", "Array berisi satu"),
                CuratedEntry("random", "mod", "Submodul bilangan acak numpy"),
                CuratedEntry("linalg", "mod", "Submodul aljabar linier"),
                CuratedEntry("mean", "fn", "Rata-rata elemen array"),
                CuratedEntry("median", "fn", "Nilai tengah array"),
                CuratedEntry("std", "fn", "Simpangan baku"),
                CuratedEntry("sum", "fn", "Jumlah elemen array"),
                CuratedEntry("where", "fn", "Pilih nilai berdasarkan kondisi"),
                CuratedEntry("unique", "fn", "Elemen unik terurut"),
                CuratedEntry("concatenate", "fn", "Gabung array sepanjang sumbu"),
                CuratedEntry("dot", "fn", "Hasil kali titik / matriks")
            ),
            "numpy.random" to listOf(
                CuratedEntry("seed", "fn", "Atur seed acak deterministik"),
                CuratedEntry("default_rng", "fn", "Generator RNG modern numpy"),
                CuratedEntry("normal", "fn", "Sampel distribusi Normal/Gaussian"),
                CuratedEntry("uniform", "fn", "Sampel distribusi seragam"),
                CuratedEntry("randint", "fn", "Bilangan bulat acak dalam rentang"),
                CuratedEntry("rand", "fn", "Sampel seragam [0, 1)"),
                CuratedEntry("randn", "fn", "Sampel Normal baku"),
                CuratedEntry("choice", "fn", "Ambil sampel acak dari array")
            ),
            "scipy" to listOf(
                CuratedEntry("stats", "mod", "Distribusi & uji hipotesis statistik"),
                CuratedEntry("optimize", "mod", "Optimasi & root finding"),
                CuratedEntry("signal", "mod", "Pemrosesan sinyal & filter"),
                CuratedEntry("linalg", "mod", "Aljabar linier lanjutan"),
                CuratedEntry("spatial", "mod", "Jarak & KDTree spasial"),
                CuratedEntry("interpolate", "mod", "Interpolasi kurva 1D/2D")
            ),
            "scipy.stats" to listOf(
                CuratedEntry("ttest_ind", "fn", "Uji-t 2 sampel independen"),
                CuratedEntry("ttest_rel", "fn", "Uji-t sampel berpasangan"),
                CuratedEntry("pearsonr", "fn", "Korelasi linier Pearson & p-value"),
                CuratedEntry("spearmanr", "fn", "Korelasi peringkat Spearman"),
                CuratedEntry("chi2_contingency", "fn", "Uji Chi-square tabel kontingensi"),
                CuratedEntry("norm", "var", "Objek distribusi Normal"),
                CuratedEntry("zscore", "fn", "Hitung skor-z ternormalisasi")
            ),
            "matplotlib" to listOf(
                CuratedEntry("pyplot", "mod", "Antarmuka plotting stateful plt")
            ),
            "matplotlib.pyplot" to listOf(
                CuratedEntry("subplots", "fn", "Buat figure dan grid axes"),
                CuratedEntry("figure", "fn", "Buat kanvas figure baru"),
                CuratedEntry("plot", "fn", "Plot garis / marker y vs x"),
                CuratedEntry("scatter", "fn", "Plot sebar x vs y"),
                CuratedEntry("bar", "fn", "Diagram batang vertikal"),
                CuratedEntry("hist", "fn", "Plot histogram distribusi"),
                CuratedEntry("title", "fn", "Tetapkan judul grafik"),
                CuratedEntry("xlabel", "fn", "Tetapkan label sumbu X"),
                CuratedEntry("ylabel", "fn", "Tetapkan label sumbu Y"),
                CuratedEntry("legend", "fn", "Tampilkan legenda grafik"),
                CuratedEntry("grid", "fn", "Tampilkan garis kisi"),
                CuratedEntry("tight_layout", "fn", "Rapikan margin antar subplot"),
                CuratedEntry("show", "fn", "Tampilkan semua figure aktif")
            ),
            "midgard" to listOf(
                CuratedEntry("load_dataset", "fn", "Muat CSV contoh offline ke DataFrame"),
                CuratedEntry("list_datasets", "fn", "Daftar CSV tersedia di Midgard")
            )
        )
    }

    private fun buildSignatureCatalog(): Map<String, SignatureSpec> {
        val specs = listOf(
            SignatureSpec(
                canonicalName = "seaborn.scatterplot",
                summary = "Draw a scatter plot with optional hue, size, and style groupings.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "hue" to "None",
                    "size" to "None", "style" to "None", "palette" to "None", "alpha" to "None", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.lineplot",
                summary = "Draw a line plot with possibility of several semantic groupings.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "hue" to "None",
                    "style" to "None", "markers" to "None", "errorbar" to "('ci', 95)", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.histplot",
                summary = "Plot univariate or bivariate histograms with optional KDE.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "hue" to "None",
                    "bins" to "'auto'", "kde" to "False", "stat" to "'count'", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.boxplot",
                summary = "Draw a box plot to show distributions across categories.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "hue" to "None",
                    "palette" to "None", "orient" to "None", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.barplot",
                summary = "Show point estimates and confidence intervals as rectangular bars.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "hue" to "None",
                    "estimator" to "'mean'", "errorbar" to "('ci', 95)", "palette" to "None", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.heatmap",
                summary = "Plot rectangular data as a color-encoded matrix.",
                params = listOf(
                    "data" to null, "vmin" to "None", "vmax" to "None", "cmap" to "None",
                    "annot" to "None", "fmt" to "'.2g'", "linewidths" to "0", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.pairplot",
                summary = "Plot pairwise relationships in a dataset.",
                params = listOf(
                    "data" to null, "hue" to "None", "vars" to "None",
                    "kind" to "'scatter'", "diag_kind" to "'auto'", "palette" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.countplot",
                summary = "Show the counts of observations in each categorical bin.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "hue" to "None",
                    "palette" to "None", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.violinplot",
                summary = "Draw a combination of boxplot and kernel density estimate.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "hue" to "None",
                    "split" to "False", "inner" to "'box'", "palette" to "None", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.regplot",
                summary = "Plot data and a linear regression model fit.",
                params = listOf(
                    "data" to "None", "x" to "None", "y" to "None", "ci" to "95",
                    "scatter" to "True", "fit_reg" to "True", "ax" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "seaborn.load_dataset",
                summary = "Muat dataset CSV contoh offline dari folder lokal Midgard.",
                params = listOf("name" to null, "cache" to "True")
            ),
            SignatureSpec(
                canonicalName = "pandas.read_csv",
                summary = "Read a comma-separated values (csv) file into DataFrame.",
                params = listOf(
                    "filepath_or_buffer" to null, "sep" to "','", "header" to "'infer'",
                    "names" to "None", "usecols" to "None", "nrows" to "None", "encoding" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "pandas.DataFrame",
                summary = "Two-dimensional, size-mutable, potentially heterogeneous tabular data.",
                params = listOf(
                    "data" to "None", "index" to "None", "columns" to "None", "dtype" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "pandas.merge",
                summary = "Merge DataFrame or named Series objects with a database-style join.",
                params = listOf(
                    "left" to null, "right" to null, "how" to "'inner'",
                    "on" to "None", "left_on" to "None", "right_on" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "pandas.concat",
                summary = "Concatenate pandas objects along a particular axis.",
                params = listOf(
                    "objs" to null, "axis" to "0", "join" to "'outer'", "ignore_index" to "False"
                )
            ),
            SignatureSpec(
                canonicalName = "df.groupby",
                summary = "Group DataFrame using a mapper or by a Series of columns.",
                params = listOf("by" to "None", "axis" to "0", "as_index" to "True", "sort" to "True")
            ),
            SignatureSpec(
                canonicalName = "df.sort_values",
                summary = "Sort by the values along either axis.",
                params = listOf(
                    "by" to null, "axis" to "0", "ascending" to "True",
                    "inplace" to "False", "na_position" to "'last'"
                )
            ),
            SignatureSpec(
                canonicalName = "df.fillna",
                summary = "Fill NA/NaN values using the specified method or value.",
                params = listOf("value" to "None", "method" to "None", "axis" to "None", "inplace" to "False")
            ),
            SignatureSpec(
                canonicalName = "df.drop",
                summary = "Drop specified labels from rows or columns.",
                params = listOf(
                    "labels" to "None", "axis" to "0", "index" to "None",
                    "columns" to "None", "inplace" to "False"
                )
            ),
            SignatureSpec(
                canonicalName = "numpy.arange",
                summary = "Return evenly spaced values within a given interval.",
                params = listOf("start" to null, "stop" to "None", "step" to "1", "dtype" to "None")
            ),
            SignatureSpec(
                canonicalName = "numpy.linspace",
                summary = "Return evenly spaced numbers over a specified interval.",
                params = listOf("start" to null, "stop" to null, "num" to "50", "endpoint" to "True", "dtype" to "None")
            ),
            SignatureSpec(
                canonicalName = "numpy.random.normal",
                summary = "Draw random samples from a normal (Gaussian) distribution.",
                params = listOf("loc" to "0.0", "scale" to "1.0", "size" to "None")
            ),
            SignatureSpec(
                canonicalName = "matplotlib.pyplot.subplots",
                summary = "Create a figure and a set of subplots.",
                params = listOf(
                    "nrows" to "1", "ncols" to "1", "sharex" to "False",
                    "sharey" to "False", "figsize" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "matplotlib.pyplot.plot",
                summary = "Plot y versus x as lines and/or markers.",
                params = listOf("*args" to null, "label" to "None", "color" to "None", "linestyle" to "None", "marker" to "None")
            ),
            SignatureSpec(
                canonicalName = "matplotlib.pyplot.scatter",
                summary = "A scatter plot of y vs. x with varying marker size and/or color.",
                params = listOf("x" to null, "y" to null, "s" to "None", "c" to "None", "alpha" to "None", "label" to "None")
            ),
            SignatureSpec(
                canonicalName = "matplotlib.pyplot.hist",
                summary = "Compute and plot a histogram.",
                params = listOf("x" to null, "bins" to "None", "density" to "False", "alpha" to "None", "label" to "None")
            ),
            SignatureSpec(
                canonicalName = "sklearn.model_selection.train_test_split",
                summary = "Split arrays or matrices into random train and test subsets.",
                params = listOf(
                    "*arrays" to null, "test_size" to "None", "train_size" to "None",
                    "random_state" to "None", "shuffle" to "True", "stratify" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "sklearn.ensemble.RandomForestClassifier",
                summary = "A random forest classifier (hindari n_jobs=-1 di HP agar hemat RAM).",
                params = listOf(
                    "n_estimators" to "100", "criterion" to "'gini'", "max_depth" to "None",
                    "min_samples_split" to "2", "random_state" to "None", "n_jobs" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "sklearn.linear_model.LogisticRegression",
                summary = "Logistic Regression (logit) classifier.",
                params = listOf(
                    "penalty" to "'l2'", "C" to "1.0", "solver" to "'lbfgs'",
                    "max_iter" to "100", "random_state" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "sklearn.preprocessing.StandardScaler",
                summary = "Standardize features by removing the mean and scaling to unit variance.",
                params = listOf("copy" to "True", "with_mean" to "True", "with_std" to "True")
            ),
            SignatureSpec(
                canonicalName = "sklearn.cluster.KMeans",
                summary = "K-Means clustering.",
                params = listOf("n_clusters" to "8", "init" to "'k-means++'", "n_init" to "'auto'", "max_iter" to "300", "random_state" to "None")
            ),
            SignatureSpec(
                canonicalName = "sklearn.decomposition.PCA",
                summary = "Principal component analysis (PCA).",
                params = listOf("n_components" to "None", "whiten" to "False", "svd_solver" to "'auto'", "random_state" to "None")
            ),
            SignatureSpec(
                canonicalName = "sklearn.model_selection.cross_val_score",
                summary = "Evaluate a score by cross-validation.",
                params = listOf(
                    "estimator" to null, "X" to null, "y" to "None",
                    "scoring" to "None", "cv" to "None", "n_jobs" to "None"
                )
            ),
            SignatureSpec(
                canonicalName = "model.fit",
                summary = "Fit estimator model from training features X and target y.",
                params = listOf("X" to null, "y" to "None")
            ),
            SignatureSpec(
                canonicalName = "model.predict",
                summary = "Predict class or target value for input samples X.",
                params = listOf("X" to null)
            ),
            SignatureSpec(
                canonicalName = "model.fit_transform",
                summary = "Fit transformer on data X and return transformed array.",
                params = listOf("X" to null, "y" to "None")
            ),
            SignatureSpec(
                canonicalName = "midgard.load_dataset",
                summary = "Muat dataset CSV bundled/impor di folder data lokal sebagai DataFrame pandas.",
                params = listOf("name" to null)
            )
        )
        return buildMap {
            for (spec in specs) {
                put(spec.canonicalName, spec)
                val shortName = spec.canonicalName.substringAfterLast('.')
                if (spec.canonicalName.startsWith("sklearn.")) {
                    putIfAbsent(shortName, spec)
                }
            }
        }
    }
}
