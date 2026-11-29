package com.roxymayford.roxterm.midgard.notebook

import com.roxymayford.roxterm.midgard.notebook.model.CellOutput
import com.roxymayford.roxterm.midgard.notebook.model.CellType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.util.Base64

class IpynbCodecTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `decode and encode round-trips Jupyter nbformat 4_5 preserving PNG plots tables errors and unknown fields`() {
        val samplePngBytes = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13)
        val samplePngBase64 = Base64.getEncoder().encodeToString(samplePngBytes)
        val plotDir = tempDir.resolve("plots").toFile()

        val jupyterFixture = """
            {
              "cells": [
                {
                  "id": "intro_md",
                  "cell_type": "markdown",
                  "metadata": { "tags": ["header"] },
                  "source": [
                    "# Analisis Iris\n",
                    "Baris kedua"
                  ],
                  "custom_cell_ext": { "pinned": true }
                },
                {
                  "id": "plot_cell",
                  "cell_type": "code",
                  "execution_count": 2,
                  "metadata": {},
                  "outputs": [
                    {
                      "output_type": "stream",
                      "name": "stdout",
                      "text": ["Training...\n", "Selesai\n"]
                    },
                    {
                      "output_type": "display_data",
                      "data": {
                        "image/png": "$samplePngBase64",
                        "text/plain": ["<Figure size 640x480>"]
                      },
                      "metadata": {}
                    },
                    {
                      "output_type": "execute_result",
                      "execution_count": 2,
                      "data": {
                        "text/plain": ["0.973"]
                      },
                      "metadata": {}
                    },
                    {
                      "output_type": "error",
                      "ename": "ValueError",
                      "evalue": "bad shape",
                      "traceback": ["Traceback ...", "ValueError: bad shape"]
                    }
                  ],
                  "source": "print('Training...')\n0.973"
                },
                {
                  "cell_type": "code",
                  "execution_count": null,
                  "metadata": {},
                  "outputs": [],
                  "source": "x = 1"
                }
              ],
              "metadata": {
                "kernelspec": {
                  "display_name": "Python 3 (ipykernel)",
                  "language": "python",
                  "name": "python3"
                },
                "colab": { "provenance": [] }
              },
              "custom_root_ext": "keep-me",
              "nbformat": 4,
              "nbformat_minor": 5
            }
        """.trimIndent()

        val decoded = IpynbCodec.decode(
            rawJson = jupyterFixture,
            fallbackId = "nb_1",
            fallbackTitle = "Analisis Iris",
            plotDir = plotDir
        )

        assertEquals(3, decoded.cells.size)
        assertEquals(CellType.MARKDOWN, decoded.cells[0].type)
        assertEquals("# Analisis Iris\nBaris kedua", decoded.cells[0].source)
        assertEquals("cell_3", decoded.cells[2].id) // cell tanpa id di nbformat lama diberi id aman

        val codeOutputs = decoded.cells[1].outputs
        assertEquals(4, codeOutputs.size)
        assertEquals(CellOutput.StreamOutput("stdout", "Training...\nSelesai\n"), codeOutputs[0])
        val imgOut = codeOutputs[1] as CellOutput.ImageOutput
        assertTrue(File(imgOut.imagePath).exists())
        assertTrue(File(imgOut.imagePath).readBytes().contentEquals(samplePngBytes))
        assertEquals(
            CellOutput.TextResultOutput(textPlain = "0.973", executionCount = 2, isDisplayData = false),
            codeOutputs[2]
        )
        assertEquals(
            CellOutput.ErrorOutput("ValueError", "bad shape", listOf("Traceback ...", "ValueError: bad shape")),
            codeOutputs[3]
        )

        val reEncoded = IpynbCodec.encode(decoded)
        assertTrue(reEncoded.contains("\"nbformat\": 4"))
        assertTrue(reEncoded.contains("\"nbformat_minor\": 5"))
        assertTrue(reEncoded.contains("\"custom_root_ext\": \"keep-me\""))
        assertTrue(reEncoded.contains("\"custom_cell_ext\""))
        assertTrue(reEncoded.contains("\"colab\""))
        assertTrue(reEncoded.contains("\"image/png\": \"$samplePngBase64\""))

        val secondDecode = IpynbCodec.decode(
            rawJson = reEncoded,
            fallbackId = "nb_1",
            fallbackTitle = "Fallback",
            plotDir = tempDir.resolve("plots2").toFile()
        )
        assertEquals("Analisis Iris", secondDecode.title)
        assertEquals(decoded.cells[0].source, secondDecode.cells[0].source)
        assertEquals(decoded.cells[1].executionCount, secondDecode.cells[1].executionCount)
        assertNotNull(secondDecode.cells[1].outputs[1] as? CellOutput.ImageOutput)
    }

    @Test
    fun `encode and decode preserve structured TableOutput metadata`() {
        val doc = com.roxymayford.roxterm.midgard.notebook.model.NotebookDocument(
            id = "tbl_nb",
            title = "Tabel Test",
            cells = listOf(
                com.roxymayford.roxterm.midgard.notebook.model.NotebookCell(
                    id = "c1",
                    type = CellType.CODE,
                    source = "df.head()",
                    executionCount = 1,
                    outputs = listOf(
                        CellOutput.TableOutput(
                            columns = listOf("a", "b"),
                            rows = listOf(listOf("1", "2")),
                            totalRows = 1000,
                            totalCols = 2,
                            truncated = true,
                            textPlain = "df",
                            textHtml = "<table></table>",
                            executionCount = 1
                        )
                    )
                )
            ),
            updatedAtEpochMs = 12345L
        )

        val encoded = IpynbCodec.encode(doc)
        val decoded = IpynbCodec.decode(encoded, "tbl_nb", "Fallback", tempDir.toFile())
        val out = decoded.cells.first().outputs.first() as CellOutput.TableOutput
        assertEquals(listOf("a", "b"), out.columns)
        assertEquals(listOf(listOf("1", "2")), out.rows)
        assertEquals(1000, out.totalRows)
        assertTrue(out.truncated)
    }
}
