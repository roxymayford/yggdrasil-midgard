package com.roxymayford.roxterm.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pengujian unit mesin tata letak pohon Yggdrasil [YggdrasilLayoutEngine]:
 * memverifikasi batang default (`lane = 0`), cabang seimbang kiri/kanan (`±1, ±2, ...`),
 * commit merge, multi-root, graf kosong, dan status pemotongan riwayat.
 */
class YggdrasilLayoutEngineTest {

    private val sampleRepo = GitRepoSummary(
        rootPath = "/home/ubuntu/RoxTerm",
        displayPath = "~/RoxTerm",
        displayName = "Yggdrasil",
        headBranch = "main",
        headCommitShort = "c1",
        defaultBranch = "main",
        upstream = "origin/main",
        ahead = 0,
        behind = 0,
        dirtyCount = 0,
        untrackedCount = 0,
        localBranchCount = 2,
        remoteBranchCount = 1,
        lastCommitEpochSec = 1795336086L
    )

    @Test
    fun `empty commit list yields valid zero-node layout preserving truncated flag`() {
        val emptyGraph = GitRepoGraph(
            repo = sampleRepo,
            branches = emptyList(),
            commits = emptyList(),
            truncated = false
        )
        val layout = YggdrasilLayoutEngine.compute(emptyGraph)
        assertTrue(layout.nodes.isEmpty())
        assertTrue(layout.edges.isEmpty())
        assertEquals(0, layout.minLane)
        assertEquals(0, layout.maxLane)
        assertFalse(layout.truncated)
    }

    @Test
    fun `linear default branch history places all commits cleanly on center trunk lane 0`() {
        val graph = GitRepoGraph(
            repo = sampleRepo,
            branches = listOf(
                GitBranchRef("main", isRemote = false, tipHash = "h3", isHead = true, isDefault = true)
            ),
            commits = listOf(
                GitCommitNode("h3", "h3", listOf("h2"), listOf("HEAD -> main"), "Roxy", 300L, "c3"),
                GitCommitNode("h2", "h2", listOf("h1"), emptyList(), "Roxy", 200L, "c2"),
                GitCommitNode("h1", "h1", emptyList(), emptyList(), "Roxy", 100L, "c1")
            ),
            truncated = false
        )
        val layout = YggdrasilLayoutEngine.compute(graph)
        assertEquals(3, layout.nodes.size)
        assertEquals(2, layout.edges.size)
        assertTrue(layout.nodes.all { it.lane == 0 && it.isTrunk })
        assertTrue(layout.edges.all { it.isTrunkEdge })
        assertTrue(layout.nodes.first().isHead)
        assertTrue(layout.nodes.last().isRoot)
    }

    @Test
    fun `branched and merged graph places main on lane 0 and balances feature branches left and right`() {
        val graph = GitRepoGraph(
            repo = sampleRepo,
            branches = listOf(
                GitBranchRef("main", isRemote = false, tipHash = "m4", isHead = true, isDefault = true),
                GitBranchRef("feature/a", isRemote = false, tipHash = "a2", isHead = false, isDefault = false),
                GitBranchRef("feature/b", isRemote = false, tipHash = "b1", isHead = false, isDefault = false)
            ),
            commits = listOf(
                GitCommitNode("m4", "m4", listOf("m3", "a2"), listOf("HEAD -> main"), "Roxy", 500L, "merge a"),
                GitCommitNode("b1", "b1", listOf("m3"), listOf("feature/b"), "Roxy", 450L, "branch b"),
                GitCommitNode("a2", "a2", listOf("a1"), listOf("feature/a"), "Roxy", 400L, "a part 2"),
                GitCommitNode("a1", "a1", listOf("m1"), emptyList(), "Roxy", 300L, "a part 1"),
                GitCommitNode("m3", "m3", listOf("m1"), emptyList(), "Roxy", 200L, "main work"),
                GitCommitNode("m1", "m1", emptyList(), emptyList(), "Roxy", 100L, "init")
            ),
            truncated = true
        )

        val layout = YggdrasilLayoutEngine.compute(graph)
        assertTrue(layout.truncated)
        val byHash = layout.nodes.associateBy { it.commit.hash }

        // Batang utama (first-parent dari main: m4 -> m3 -> m1) berada di lane 0.
        assertEquals(0, byHash.getValue("m4").lane)
        assertEquals(0, byHash.getValue("m3").lane)
        assertEquals(0, byHash.getValue("m1").lane)

        // Cabang feature/b dan feature/a harus berada di luar lane 0 dan seimbang di kanan & kiri.
        val bLane = byHash.getValue("b1").lane
        val a2Lane = byHash.getValue("a2").lane
        val a1Lane = byHash.getValue("a1").lane
        assertTrue(bLane != 0)
        assertTrue(a2Lane != 0)
        assertEquals(a2Lane, a1Lane, "Commit berurutan pada branch sama mewarisi lane yang sama")
        assertTrue(bLane != a2Lane, "Dua branch paralel tidak boleh bertabrakan pada lane sama")
        assertTrue(layout.minLane < 0 && layout.maxLane > 0, "Cabang diseimbangkan ke sisi kiri & kanan batang")

        // Terdapat tepat satu merge edge (m4 -> a2).
        assertEquals(1, layout.edges.count { it.isMergeEdge })
    }

    @Test
    fun `handles orphan multiple roots cleanly without crashing`() {
        val graph = GitRepoGraph(
            repo = sampleRepo,
            branches = listOf(
                GitBranchRef("main", isRemote = false, tipHash = "c2", isHead = true, isDefault = true),
                GitBranchRef("gh-pages", isRemote = false, tipHash = "o1", isHead = false, isDefault = false)
            ),
            commits = listOf(
                GitCommitNode("c2", "c2", listOf("c1"), listOf("main"), "Roxy", 300L, "c2"),
                GitCommitNode("c1", "c1", emptyList(), emptyList(), "Roxy", 200L, "root 1"),
                GitCommitNode("o1", "o1", emptyList(), listOf("gh-pages"), "Roxy", 150L, "orphan root")
            ),
            truncated = false
        )

        val layout = YggdrasilLayoutEngine.compute(graph)
        assertEquals(3, layout.nodes.size)
        assertEquals(2, layout.nodes.count { it.isRoot })
        // Baik main maupun orphan branch gh-pages harus tersambung ke pangkal pohon Yggdrasil.
        assertEquals(2, layout.treeConnectors.size)
        assertTrue(layout.treeConnectors.any { it.isTrunkConnector && it.nodeHash == "c2" })
        assertTrue(layout.treeConnectors.any { !it.isTrunkConnector && it.nodeHash == "o1" })
    }

    @Test
    fun `connects main and every unmerged branch tip to non-crossing tree collar anchors`() {
        val graph = GitRepoGraph(
            repo = sampleRepo,
            branches = listOf(
                GitBranchRef("main", isRemote = false, tipHash = "m3", isHead = true, isDefault = true),
                GitBranchRef("feature/left", isRemote = false, tipHash = "l1", isHead = false, isDefault = false),
                GitBranchRef("feature/right", isRemote = false, tipHash = "r1", isHead = false, isDefault = false),
                GitBranchRef("feature/outer", isRemote = false, tipHash = "o1", isHead = false, isDefault = false)
            ),
            commits = listOf(
                GitCommitNode("m3", "m3", listOf("m2"), listOf("HEAD -> main"), "Roxy", 500L, "main tip"),
                GitCommitNode("r1", "r1", listOf("m2"), listOf("feature/right"), "Roxy", 450L, "right"),
                GitCommitNode("l1", "l1", listOf("m1"), listOf("feature/left"), "Roxy", 400L, "left"),
                GitCommitNode("o1", "o1", listOf("m1"), listOf("feature/outer"), "Roxy", 350L, "outer"),
                GitCommitNode("m2", "m2", listOf("m1"), emptyList(), "Roxy", 200L, "mid"),
                GitCommitNode("m1", "m1", emptyList(), emptyList(), "Roxy", 100L, "init")
            ),
            truncated = false
        )

        val layout = YggdrasilLayoutEngine.compute(graph)
        assertTrue(layout.surfaceY > 0f)
        assertTrue(layout.nodes.all { it.y > layout.surfaceY })

        val byHash = layout.treeConnectors.associateBy { it.nodeHash }
        assertEquals(4, byHash.size)

        val mainConn = byHash.getValue("m3")
        assertTrue(mainConn.isTrunkConnector)
        assertEquals(layout.centerX, mainConn.treeAnchorX, 1e-4f)
        assertEquals(layout.surfaceY, mainConn.treeAnchorY, 1e-4f)

        // Setiap konektor ujung branch harus tersusun terurut dari kiri ke kanan tanpa menyilang.
        val sideConnectors = layout.treeConnectors.filter { !it.isTrunkConnector }.sortedBy { it.lane }
        assertEquals(3, sideConnectors.size)
        for (i in 0 until sideConnectors.size - 1) {
            assertTrue(
                sideConnectors[i].treeAnchorX < sideConnectors[i + 1].treeAnchorX,
                "Anchor pangkal pohon harus terurut dari kiri ke kanan mengikuti lane"
            )
            assertTrue(
                sideConnectors[i].nodeX < sideConnectors[i + 1].nodeX,
                "Koordinat node cabang harus terurut tanpa menyilang"
            )
        }
    }

    @Test
    fun `connects main trunk to tree even when feature branch is ahead of main`() {
        val graph = GitRepoGraph(
            repo = sampleRepo,
            branches = listOf(
                GitBranchRef("main", isRemote = false, tipHash = "m1", isHead = false, isDefault = true),
                GitBranchRef("feature/ahead", isRemote = false, tipHash = "f2", isHead = true, isDefault = false)
            ),
            commits = listOf(
                GitCommitNode("f2", "f2", listOf("f1"), listOf("HEAD -> feature/ahead"), "Roxy", 300L, "ahead 2"),
                GitCommitNode("f1", "f1", listOf("m1"), emptyList(), "Roxy", 200L, "ahead 1"),
                GitCommitNode("m1", "m1", emptyList(), listOf("main"), "Roxy", 100L, "main base")
            ),
            truncated = false
        )

        val layout = YggdrasilLayoutEngine.compute(graph)
        assertEquals(2, layout.treeConnectors.size)
        val mainConn = layout.treeConnectors.firstOrNull { it.isTrunkConnector }
        val featConn = layout.treeConnectors.firstOrNull { !it.isTrunkConnector }
        assertTrue(mainConn != null && mainConn.nodeHash == "m1")
        assertTrue(featConn != null && featConn.nodeHash == "f2")
    }

    @Test
    fun `unmerged branch tip below a merged branch gets an unobstructed corridor to tree`() {
        val graph = GitRepoGraph(
            repo = sampleRepo,
            branches = listOf(
                GitBranchRef("main", isRemote = false, tipHash = "m3", isHead = true, isDefault = true),
                GitBranchRef("feature/late", isRemote = false, tipHash = "u1", isHead = false, isDefault = false)
            ),
            commits = listOf(
                GitCommitNode("m3", "m3", listOf("m2", "c1"), listOf("HEAD -> main"), "Roxy", 400L, "merge old"),
                GitCommitNode("c1", "c1", listOf("m1"), emptyList(), "Roxy", 300L, "merged old"),
                GitCommitNode("m2", "m2", listOf("m1"), emptyList(), "Roxy", 250L, "main mid"),
                GitCommitNode("u1", "u1", listOf("m1"), listOf("feature/late"), "Roxy", 200L, "late unmerged"),
                GitCommitNode("m1", "m1", emptyList(), emptyList(), "Roxy", 100L, "init")
            ),
            truncated = false
        )

        val layout = YggdrasilLayoutEngine.compute(graph)
        val byHash = layout.nodes.associateBy { it.commit.hash }
        val mergedNode = byHash.getValue("c1")
        val unmergedNode = byHash.getValue("u1")
        assertTrue(
            mergedNode.lane != unmergedNode.lane,
            "Ujung branch terbuka tidak boleh memakai ulang lane di bawah branch lain"
        )
        assertTrue(layout.treeConnectors.any { it.nodeHash == "u1" })
        assertTrue(layout.treeConnectors.any { it.nodeHash == "m3" && it.isTrunkConnector })
    }

    @Test
    fun `rootMeanderOffsetX returns zero at surface and bends organically without crossing adjacent lanes`() {
        val surfaceY = 270f
        val laneSpacing = 96f
        for (lane in -2..2) {
            assertEquals(
                0f,
                YggdrasilLayoutEngine.rootMeanderOffsetX(surfaceY, surfaceY, lane, laneSpacing),
                1e-4f
            )
            var minX = Float.MAX_VALUE
            var maxX = Float.MIN_VALUE
            for (d in 60..1400 step 15) {
                val y = surfaceY + d
                val x = YggdrasilLayoutEngine.rootCorridorX(500f, y, surfaceY, lane, laneSpacing)
                if (x < minX) minX = x
                if (x > maxX) maxX = x
            }
            assertTrue(
                maxX - minX >= 25f,
                "Lane $lane harus berkelok cukup lebar di bawah tanah (span=${maxX - minX})"
            )
        }

        // Di setiap kedalaman, antar-lane tetap terurut ketat dari kiri ke kanan dengan jarak aman.
        for (d in 0..1600 step 10) {
            val y = surfaceY + d
            for (lane in -2..1) {
                val leftX = YggdrasilLayoutEngine.rootCorridorX(500f, y, surfaceY, lane, laneSpacing)
                val rightX = YggdrasilLayoutEngine.rootCorridorX(500f, y, surfaceY, lane + 1, laneSpacing)
                assertTrue(
                    rightX - leftX >= laneSpacing * 0.40f,
                    "Lane $lane dan ${lane + 1} tidak boleh menyilang pada kedalaman $d"
                )
            }
        }
    }

    @Test
    fun `linear trunk history bends organically rather than forming a straight vertical line`() {
        val commits = (10 downTo 1).map { idx ->
            val parent = if (idx > 1) listOf("c${idx - 1}") else emptyList()
            val refs = if (idx == 10) listOf("HEAD -> main") else emptyList()
            GitCommitNode("c$idx", "c$idx", parent, refs, "Roxy", idx * 100L, "commit $idx")
        }
        val graph = GitRepoGraph(
            repo = sampleRepo,
            branches = listOf(
                GitBranchRef("main", isRemote = false, tipHash = "c10", isHead = true, isDefault = true)
            ),
            commits = commits,
            truncated = false
        )
        val layout = YggdrasilLayoutEngine.compute(graph)
        assertTrue(layout.nodes.all { it.lane == 0 && it.isTrunk })
        val minX = layout.nodes.minOf { it.x }
        val maxX = layout.nodes.maxOf { it.x }
        assertTrue(maxX - minX >= 20f, "Akar utama harus berkelok organik, bukan garis lurus (span=${maxX - minX})")
    }
}
