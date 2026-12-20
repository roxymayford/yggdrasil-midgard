package com.roxymayford.roxterm.data.tmux

import com.roxymayford.roxterm.domain.model.ProjectDirectoryResolver
import com.roxymayford.roxterm.domain.model.ProjectEnvironmentTag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit untuk parsing direktori proyek terdeteksi otomatis (`PROD`, `LOCAL`, `HOME`, `ACTIVE`),
 * penyaringan folder kontainer biasa, penyusunan nama sesi unik, serta validasi skrip deteksi.
 */
class ProjectDirectoryParserTest {

    @Test
    fun `parses server projects into prioritized local prod and home entries`() {
        val raw = listOf(
            "HOME\t/home/ubuntu",
            "TMUX\t/home/ubuntu",
            "TMUX\t/home/ubuntu/RoxTerm",
            "DIR\t/home/ubuntu/projects\tfolder",
            "DIR\t/home/ubuntu/projects/side-api\tgit,go",
            "DIR\t/home/ubuntu/Anelinda\tgit,docker,make",
            "DIR\t/home/ubuntu/RoxTerm\tgit,gradle",
            "DIR\t/home/ubuntu/playwright-demo\tnode",
            "DIR\t/opt/anelinda/deploy\tdocker,prod,env",
            "DIR\t/home/ubuntu/scratch-notes\tfolder"
        ).joinToString("\n")

        val parsed = ProjectDirectoryParser.parseDiscoveryOutput(raw)

        // Kontainer ~/projects yang punya subproyek side-api disaring otomatis, sedangkan scratch-notes dipertahankan.
        assertFalse(parsed.any { it.path == "/home/ubuntu/projects" })
        assertTrue(parsed.any { it.path == "/home/ubuntu/scratch-notes" })

        val anelindaProd = parsed.first { it.path == "/opt/anelinda/deploy" }
        assertEquals("anelinda / deploy", anelindaProd.displayName)
        assertEquals("/opt/anelinda/deploy", anelindaProd.displayPath)
        assertEquals(ProjectEnvironmentTag.PROD, anelindaProd.environmentTag)
        assertEquals(listOf("docker", "env"), anelindaProd.markers)

        val anelindaLocal = parsed.first { it.path == "/home/ubuntu/Anelinda" }
        assertEquals("Anelinda", anelindaLocal.displayName)
        assertEquals("~/Anelinda", anelindaLocal.displayPath)
        assertEquals(ProjectEnvironmentTag.LOCAL, anelindaLocal.environmentTag)
        assertEquals(listOf("git", "docker", "make"), anelindaLocal.markers)

        val roxterm = parsed.first { it.path == "/home/ubuntu/RoxTerm" }
        assertEquals("RoxTerm", roxterm.displayName)
        assertEquals("~/RoxTerm", roxterm.displayPath)
        assertEquals(ProjectEnvironmentTag.LOCAL, roxterm.environmentTag)
        assertTrue(roxterm.isActiveTmuxWorkdir)

        val home = parsed.last()
        assertEquals(ProjectEnvironmentTag.HOME, home.environmentTag)
        assertEquals("Home (~)", home.displayName)
        assertEquals("~", home.displayPath)
        assertTrue(home.isActiveTmuxWorkdir)

        // Proyek berpenanda berada sebelum folder biasa dan Home (~).
        val scratchIndex = parsed.indexOfFirst { it.path == "/home/ubuntu/scratch-notes" }
        val anelindaIndex = parsed.indexOfFirst { it.path == "/home/ubuntu/Anelinda" }
        assertTrue(anelindaIndex in 0 until scratchIndex)
    }

    @Test
    fun `suggests clean distinct tmux session names for prod local and duplicate folders`() {
        val raw = listOf(
            "HOME\t/home/ubuntu",
            "DIR\t/home/ubuntu/Anelinda\tgit,docker",
            "DIR\t/opt/anelinda/deploy\tdocker,prod,env",
            "DIR\t/home/ubuntu/RoxTerm\tgit,gradle"
        ).joinToString("\n")
        val dirs = ProjectDirectoryParser.parseDiscoveryOutput(raw)

        val prod = dirs.first { it.path == "/opt/anelinda/deploy" }
        val local = dirs.first { it.path == "/home/ubuntu/Anelinda" }
        val roxterm = dirs.first { it.path == "/home/ubuntu/RoxTerm" }
        val home = dirs.first { it.environmentTag == ProjectEnvironmentTag.HOME }

        assertEquals(
            "anelinda-prod",
            ProjectDirectoryResolver.suggestSessionName(prod, emptyList(), dirs)
        )
        assertEquals(
            "anelinda-local",
            ProjectDirectoryResolver.suggestSessionName(local, emptyList(), dirs)
        )
        assertEquals(
            "roxterm",
            ProjectDirectoryResolver.suggestSessionName(roxterm, emptyList(), dirs)
        )
        assertEquals(
            "roxterm-2",
            ProjectDirectoryResolver.suggestSessionName(roxterm, listOf("roxterm"), dirs)
        )
        assertEquals(
            "",
            ProjectDirectoryResolver.suggestSessionName(home, emptyList(), dirs)
        )
    }

    @Test
    fun `mergeWithFallback keeps Home and remembered roster workdirs when offline`() {
        val fallback = ProjectDirectoryResolver.mergeWithFallback(
            discovered = emptyList(),
            knownRosterWorkdirs = listOf("~", "/opt/anelinda/deploy", "/home/ubuntu/RoxTerm")
        )

        assertTrue(fallback.any { it.environmentTag == ProjectEnvironmentTag.HOME })
        assertTrue(fallback.any { it.path == "/opt/anelinda/deploy" && it.environmentTag == ProjectEnvironmentTag.PROD })
        assertTrue(fallback.any { it.path == "/home/ubuntu/RoxTerm" })
    }

    @Test
    fun `discovery shell script avoids single quotes and builds valid sh -c command`() {
        assertFalse(ProjectDirectoryParser.DISCOVER_PROJECTS_SHELL_SCRIPT.contains('\''))
        val cmd = ProjectDirectoryParser.buildDiscoveryCommand()
        assertTrue(cmd.startsWith("sh -c '"))
        assertTrue(cmd.endsWith("'"))
    }
}
