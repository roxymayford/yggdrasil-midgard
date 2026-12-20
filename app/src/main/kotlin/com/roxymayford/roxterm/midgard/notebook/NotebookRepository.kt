package com.roxymayford.roxterm.midgard.notebook

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import com.roxymayford.roxterm.midgard.notebook.model.NotebookCell
import com.roxymayford.roxterm.midgard.notebook.model.NotebookDocument
import com.roxymayford.roxterm.midgard.notebook.model.NotebookSummary
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Penyimpanan berkas `.ipynb` (nbformat 4.5) di `filesDir/midgard/notebooks/` dengan penulisan atomik.
 */
class FileNotebookRepository(
    private val notebooksDir: File,
    private val plotDir: File,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) : NotebookStore {

    private val starterMarkerFile: File = File(notebooksDir, ".starter_created")

    override suspend fun listNotebooks(): List<NotebookSummary> = withContext(dispatchers.io) {
        ensureDirectoriesAndStarter()
        val files = notebooksDir.listFiles { file ->
            file.isFile && file.name.endsWith(".ipynb") && !file.name.endsWith(".tmp")
        }.orEmpty()

        files.mapNotNull { file ->
            val id = file.name.removeSuffix(".ipynb")
            if (!SAFE_ID_REGEX.matches(id)) return@mapNotNull null
            runCatching {
                val raw = file.readText(Charsets.UTF_8)
                val doc = IpynbCodec.decode(
                    rawJson = raw,
                    fallbackId = id,
                    fallbackTitle = id,
                    plotDir = plotDir
                )
                NotebookSummary(
                    id = doc.id,
                    title = doc.title,
                    cellCount = doc.cells.size,
                    updatedAtEpochMs = doc.updatedAtEpochMs
                )
            }.onFailure { err ->
                SafeLogger.w(TAG, "Skipping unreadable notebook $id", err)
            }.getOrNull()
        }.sortedByDescending { it.updatedAtEpochMs }
    }

    override suspend fun loadNotebook(id: String): NotebookDocument? = withContext(dispatchers.io) {
        val safeId = sanitizeIdOrNull(id) ?: return@withContext null
        ensureDirectoriesAndStarter()
        val target = File(notebooksDir, "$safeId.ipynb")
        if (!target.exists() || !target.isFile) {
            return@withContext null
        }
        runCatching {
            val raw = target.readText(Charsets.UTF_8)
            IpynbCodec.decode(
                rawJson = raw,
                fallbackId = safeId,
                fallbackTitle = safeId,
                plotDir = plotDir
            )
        }.onFailure { err ->
            SafeLogger.w(TAG, "Failed loading notebook $safeId", err)
        }.getOrNull()
    }

    override suspend fun saveNotebook(document: NotebookDocument): Result<NotebookDocument> =
        withContext(dispatchers.io) {
            runCatching {
                ensureDirectoriesExist()
                val safeId = sanitizeIdOrNull(document.id)
                    ?: throw IllegalArgumentException("ID notebook tidak valid: ${document.id}")
                val updated = document.copy(
                    id = safeId,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                val encoded = IpynbCodec.encode(updated)
                writeAtomicUtf8(File(notebooksDir, "$safeId.ipynb"), encoded)
                updated
            }
        }

    override suspend fun createNotebook(title: String): Result<NotebookDocument> =
        withContext(dispatchers.io) {
            runCatching {
                ensureDirectoriesExist()
                val cleanTitle = title.trim().ifEmpty { "Notebook Baru" }
                val newId = generateNotebookId(cleanTitle)
                val doc = NotebookDocument(
                    id = newId,
                    title = cleanTitle,
                    cells = listOf(
                        NotebookCell(
                            id = "cell_${UUID.randomUUID().toString().replace("-", "").take(10)}",
                            type = CellType.CODE,
                            source = ""
                        )
                    ),
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                val encoded = IpynbCodec.encode(doc)
                writeAtomicUtf8(File(notebooksDir, "$newId.ipynb"), encoded)
                doc
            }
        }

    override suspend fun renameNotebook(id: String, newTitle: String): Result<NotebookSummary> =
        withContext(dispatchers.io) {
            runCatching {
                val existing = loadNotebook(id)
                    ?: throw IllegalArgumentException("Notebook tidak ditemukan")
                val cleanTitle = newTitle.trim()
                require(cleanTitle.isNotEmpty()) { "Judul notebook tidak boleh kosong" }
                val updated = existing.copy(
                    title = cleanTitle,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                writeAtomicUtf8(File(notebooksDir, "${updated.id}.ipynb"), IpynbCodec.encode(updated))
                NotebookSummary(updated.id, updated.title, updated.cells.size, updated.updatedAtEpochMs)
            }
        }

    override suspend fun duplicateNotebook(id: String): Result<NotebookSummary> =
        withContext(dispatchers.io) {
            runCatching {
                val existing = loadNotebook(id)
                    ?: throw IllegalArgumentException("Notebook tidak ditemukan")
                val copyTitle = "${existing.title} (Salinan)"
                val newId = generateNotebookId(copyTitle)
                val copyDoc = existing.copy(
                    id = newId,
                    title = copyTitle,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                writeAtomicUtf8(File(notebooksDir, "$newId.ipynb"), IpynbCodec.encode(copyDoc))
                NotebookSummary(copyDoc.id, copyDoc.title, copyDoc.cells.size, copyDoc.updatedAtEpochMs)
            }
        }

    override suspend fun deleteNotebook(id: String): Result<Unit> =
        withContext(dispatchers.io) {
            runCatching {
                val safeId = sanitizeIdOrNull(id)
                    ?: throw IllegalArgumentException("ID notebook tidak valid")
                val file = File(notebooksDir, "$safeId.ipynb")
                if (file.exists()) {
                    check(file.delete()) { "Gagal menghapus berkas notebook" }
                }
                Unit
            }
        }

    override suspend fun importIpynb(rawJson: String, suggestedTitle: String): Result<NotebookDocument> =
        withContext(dispatchers.io) {
            runCatching {
                ensureDirectoriesExist()
                val cleanTitle = suggestedTitle.trim().removeSuffix(".ipynb").ifEmpty { "Imported Notebook" }
                val newId = generateNotebookId(cleanTitle)
                val decoded = IpynbCodec.decode(
                    rawJson = rawJson,
                    fallbackId = newId,
                    fallbackTitle = cleanTitle,
                    plotDir = plotDir
                )
                val doc = decoded.copy(
                    id = newId,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
                writeAtomicUtf8(File(notebooksDir, "$newId.ipynb"), IpynbCodec.encode(doc))
                doc
            }
        }

    override fun exportIpynbJson(document: NotebookDocument): String {
        return IpynbCodec.encode(document)
    }

    private fun ensureDirectoriesExist() {
        if (!notebooksDir.exists()) {
            notebooksDir.mkdirs()
        }
        if (!plotDir.exists()) {
            plotDir.mkdirs()
        }
    }

    private fun ensureDirectoriesAndStarter() {
        ensureDirectoriesExist()
        val hasAnyIpynb = notebooksDir.listFiles { f ->
            f.isFile && f.name.endsWith(".ipynb") && !f.name.endsWith(".tmp")
        }?.isNotEmpty() == true
        if (!hasAnyIpynb && !starterMarkerFile.exists()) {
            val starter = buildStarterNotebook()
            writeAtomicUtf8(File(notebooksDir, "${starter.id}.ipynb"), IpynbCodec.encode(starter))
            runCatching { starterMarkerFile.writeText("1\n", Charsets.UTF_8) }
        }
    }

    private fun buildStarterNotebook(): NotebookDocument {
        return NotebookDocument(
            id = "getting_started",
            title = "Getting Started Midgard",
            cells = listOf(
                NotebookCell(
                    id = "md_welcome",
                    type = CellType.MARKDOWN,
                    source = "# Selamat Datang di Midgard\n" +
                        "Notebook Python `3.10.22` ini berjalan **100% offline** di HP (`:midgard_kernel`).\n\n" +
                        "- Dataset contoh tersedia lokal: `iris`, `tips`, `penguins`\n" +
                        "- Gunakan `midgard.load_dataset(\"iris\")` atau `pd.read_csv(\"iris.csv\")`"
                ),
                NotebookCell(
                    id = "code_iris",
                    type = CellType.CODE,
                    source = "import numpy as np\n" +
                        "import pandas as pd\n\n" +
                        "df = midgard.load_dataset(\"iris\")\n" +
                        "df.head()"
                ),
                NotebookCell(
                    id = "code_plot",
                    type = CellType.CODE,
                    source = "import matplotlib.pyplot as plt\n" +
                        "import seaborn as sns\n\n" +
                        "plt.figure(figsize=(6, 4))\n" +
                        "sns.scatterplot(data=df, x=\"sepal_length\", y=\"petal_length\", hue=\"species\")\n" +
                        "plt.title(\"Iris Dataset (Offline)\")"
                ),
                NotebookCell(
                    id = "code_sklearn",
                    type = CellType.CODE,
                    source = "from sklearn.model_selection import train_test_split\n" +
                        "from sklearn.ensemble import RandomForestClassifier\n" +
                        "from sklearn.metrics import accuracy_score\n\n" +
                        "X = df.drop(columns=[\"species\"])\n" +
                        "y = df[\"species\"]\n" +
                        "X_train, X_test, y_train, y_test = train_test_split(X, y, test_size=0.25, random_state=42)\n" +
                        "clf = RandomForestClassifier(n_estimators=50, random_state=42)\n" +
                        "clf.fit(X_train, y_train)\n" +
                        "accuracy_score(y_test, clf.predict(X_test))"
                )
            ),
            updatedAtEpochMs = System.currentTimeMillis()
        )
    }

    private fun writeAtomicUtf8(target: File, content: String) {
        val parent = target.parentFile ?: notebooksDir
        if (!parent.exists()) {
            parent.mkdirs()
        }
        val tmp = File(parent, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            if (target.exists()) {
                target.delete()
            }
            check(tmp.renameTo(target)) { "Gagal mengganti berkas atomik ke ${target.name}" }
        }
    }

    private fun sanitizeIdOrNull(raw: String): String? {
        val trimmed = raw.trim()
        return if (SAFE_ID_REGEX.matches(trimmed)) trimmed else null
    }

    private fun generateNotebookId(title: String): String {
        val slug = title.lowercase()
            .replace(Regex("""[^a-z0-9_-]+"""), "_")
            .trim('_')
            .take(28)
            .ifEmpty { "notebook" }
        val suffix = UUID.randomUUID().toString().replace("-", "").take(6)
        return "${slug}_$suffix"
    }

    companion object {
        private const val TAG = "FileNotebookRepo"
        private val SAFE_ID_REGEX = Regex("""^[A-Za-z0-9_-]{1,64}$""")
    }
}
