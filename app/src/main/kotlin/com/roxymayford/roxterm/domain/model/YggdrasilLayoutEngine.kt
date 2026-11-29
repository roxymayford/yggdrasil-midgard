package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.sin

/**
 * Satu node commit yang sudah diposisikan di kanvas pohon Yggdrasil.
 */
@Immutable
data class YggdrasilPlacedNode(
    val commit: GitCommitNode,
    val lane: Int,
    val rowIndex: Int,
    val x: Float,
    val y: Float,
    val isTrunk: Boolean,
    val isHead: Boolean,
    val isBranchTip: Boolean,
    val isRoot: Boolean,
    val branchLabels: List<String>
)

/**
 * Satu segmen cabang/batang penghubung antara commit anak (atas) dan induknya (bawah).
 */
@Immutable
data class YggdrasilPlacedEdge(
    val fromHash: String,
    val toHash: String,
    val fromX: Float,
    val fromY: Float,
    val toX: Float,
    val toY: Float,
    val fromLane: Int,
    val toLane: Int,
    val isTrunkEdge: Boolean,
    val isMergeEdge: Boolean
)

/**
 * Segmen akar penghubung antara pangkal batang Pohon Yggdrasil di permukaan tanah (`surfaceY`)
 * dengan ujung atas branch (`main` atau *end branch*) di dalam tanah.
 */
@Immutable
data class YggdrasilTreeConnector(
    val nodeHash: String,
    val lane: Int,
    val treeAnchorX: Float,
    val treeAnchorY: Float,
    val nodeX: Float,
    val nodeY: Float,
    val isTrunkConnector: Boolean,
    val branchLabels: List<String>
)

/**
 * Hasil tata letak deterministik jaringan akar Yggdrasil siap gambar pada fase Draw tanpa alokasi.
 */
@Immutable
data class YggdrasilLayout(
    val nodes: List<YggdrasilPlacedNode>,
    val edges: List<YggdrasilPlacedEdge>,
    val treeConnectors: List<YggdrasilTreeConnector> = emptyList(),
    val minLane: Int,
    val maxLane: Int,
    val canvasWidth: Float,
    val canvasHeight: Float,
    val centerX: Float,
    val surfaceY: Float = 270f,
    val laneSpacing: Float = 96f,
    val trunkCount: Int,
    val branchLaneCount: Int,
    val truncated: Boolean
)

/**
 * Mesin tata letak murni (zero Android dependency) yang mengubah [GitRepoGraph] menjadi
 * struktur **Pohon Yggdrasil di permukaan tanah + sistem akar bawah tanah**:
 * - **Permukaan Tanah (`surfaceY`):** Pohon Yggdrasil berdiri di pusat (`centerX`), menerima sambungan
 *   langsung dari ujung `main`/default dan setiap *end branch* yang tumbuh dari bawah tanah.
 * - **Lane `0` (Akar tunggang utama):** rantai *first-parent* dari ujung branch default (`main`/`master`).
 * - **Lane `±1, ±2, ...` (Akar cabang):** branch lain diseimbangkan bergantian kanan & kiri agar tiap
 *   ujung branch punya koridor bersih ke pangkal pohon tanpa bertabrakan.
 * - **Atas -> Bawah:** ujung `branch` / `main` berada di tanah atas (menyambung ke pohon), riwayat
 *   lebih tua menembus tanah lebih dalam menuju akar awal (`isRoot`).
 */
object YggdrasilLayoutEngine {

    /**
     * Menghitung simpangan horizontal alami akar yang berkelok pada kedalaman [y] di bawah [surfaceY].
     * Amplitudo dibatasi ketat agar antar-lane tidak pernah saling menyilang.
     */
    fun rootMeanderOffsetX(
        y: Float,
        surfaceY: Float,
        lane: Int,
        laneSpacing: Float
    ): Float {
        val depth = (y - surfaceY).coerceAtLeast(0f)
        if (depth <= 0f || laneSpacing <= 0f) return 0f

        val t = (depth / 52f).coerceIn(0f, 1f)
        val surfaceBlend = t * t * (3f - 2f * t)
        val maxAmp = (laneSpacing * 0.28f).coerceAtMost(32f)
        val lanePhase = when (lane) {
            0 -> 0.45f
            else -> lane * 1.93f + if (lane > 0) 0.72f else -0.58f
        }
        val omega1 = (2.0 * PI / 260.0).toFloat()
        val omega2 = (2.0 * PI / 128.0).toFloat()
        val wave = 0.66f * sin(depth * omega1 + lanePhase) +
            0.34f * sin(depth * omega2 + lanePhase * 1.71f + 0.9f)
        return wave * maxAmp * surfaceBlend
    }

    /**
     * Mengembalikan koordinat X koridor akar organik untuk [lane] pada kedalaman [y].
     */
    fun rootCorridorX(
        centerX: Float,
        y: Float,
        surfaceY: Float,
        lane: Int,
        laneSpacing: Float
    ): Float = centerX + lane * laneSpacing + rootMeanderOffsetX(y, surfaceY, lane, laneSpacing)

    /**
     * Menghitung koordinat node, edge akar, dan konektor pangkal pohon Yggdrasil dari [graph].
     */
    fun compute(
        graph: GitRepoGraph,
        laneSpacing: Float = 96f,
        rowSpacing: Float = 62f,
        topPadding: Float = 348f,
        bottomPadding: Float = 96f,
        horizontalPadding: Float = 248f
    ): YggdrasilLayout {
        val surfaceY = (topPadding - 78f).coerceAtLeast(topPadding * 0.65f)
        val commits = graph.commits
        if (commits.isEmpty()) {
            return YggdrasilLayout(
                nodes = emptyList(),
                edges = emptyList(),
                treeConnectors = emptyList(),
                minLane = 0,
                maxLane = 0,
                canvasWidth = horizontalPadding * 2f,
                canvasHeight = topPadding + bottomPadding,
                centerX = horizontalPadding,
                surfaceY = surfaceY,
                laneSpacing = laneSpacing,
                trunkCount = 0,
                branchLaneCount = 0,
                truncated = graph.truncated
            )
        }

        val commitByHash = HashMap<String, GitCommitNode>(commits.size)
        val rowIndexByHash = HashMap<String, Int>(commits.size)
        for (i in commits.indices) {
            val c = commits[i]
            commitByHash[c.hash] = c
            rowIndexByHash[c.hash] = i
        }

        val trunkTipHash = resolveTrunkTipHash(graph, commits, commitByHash)
        val trunkHashes = traceFirstParentChain(trunkTipHash, commitByHash)

        // Kumpulkan seluruh hash yang dipakai sebagai parent di dalam graf untuk deteksi ujung branch.
        val referencedAsParent = HashSet<String>(commits.size)
        for (c in commits) {
            for (parentHash in c.parents) {
                if (commitByHash.containsKey(parentHash)) {
                    referencedAsParent.add(parentHash)
                }
            }
        }

        val laneByHash = HashMap<String, Int>(commits.size)
        val reservedLane = HashMap<String, Int>(commits.size)
        val laneBusyUntilRow = HashMap<Int, Int>()

        for (row in commits.indices) {
            val commit = commits[row]
            val lane = if (commit.hash in trunkHashes) {
                0
            } else {
                reservedLane[commit.hash]
                    ?: if (commit.hash !in referencedAsParent) {
                        // Ujung branch terbuka harus bebas dari node lain di atasnya agar koridornya ke pohon bersih.
                        pickUnusedAlternatingLane(laneBusyUntilRow)
                    } else {
                        pickFreeAlternatingLane(row, laneBusyUntilRow)
                    }
            }
            laneByHash[commit.hash] = lane
            laneBusyUntilRow[lane] = maxOf(laneBusyUntilRow[lane] ?: -1, row)

            val firstParentHash = commit.parents.firstOrNull()?.takeIf { commitByHash.containsKey(it) }
            if (firstParentHash != null) {
                val parentRow = rowIndexByHash[firstParentHash] ?: row
                if (lane != 0) {
                    if (firstParentHash !in trunkHashes && !reservedLane.containsKey(firstParentHash)) {
                        reservedLane[firstParentHash] = lane
                        laneBusyUntilRow[lane] = maxOf(laneBusyUntilRow[lane] ?: -1, parentRow)
                    } else {
                        laneBusyUntilRow[lane] = maxOf(laneBusyUntilRow[lane] ?: -1, parentRow)
                    }
                }
            }

            // Parent ke-2..n (merge branch) diberi lane dahan tersendiri bila belum masuk trunk/reserved.
            for (pIdx in 1 until commit.parents.size) {
                val mergeParent = commit.parents[pIdx]
                if (!commitByHash.containsKey(mergeParent)) continue
                if (mergeParent in trunkHashes || reservedLane.containsKey(mergeParent)) continue
                val mergeRow = rowIndexByHash[mergeParent] ?: row
                val branchLane = pickFreeAlternatingLane(row, laneBusyUntilRow)
                reservedLane[mergeParent] = branchLane
                laneBusyUntilRow[branchLane] = maxOf(laneBusyUntilRow[branchLane] ?: -1, mergeRow)
            }
        }

        var minLane = 0
        var maxLane = 0
        val distinctBranchLanes = HashSet<Int>()
        for (lane in laneByHash.values) {
            if (lane < minLane) minLane = lane
            if (lane > maxLane) maxLane = lane
            if (lane != 0) distinctBranchLanes.add(lane)
        }

        val leftLanes = -minLane
        val rightLanes = maxLane
        val centerX = horizontalPadding + leftLanes * laneSpacing
        val canvasWidth = horizontalPadding * 2f + (leftLanes + rightLanes) * laneSpacing
        val canvasHeight = topPadding + bottomPadding + (commits.size - 1).coerceAtLeast(0) * rowSpacing

        val headTipHash = resolveHeadCommitHash(graph, commits, commitByHash)
        val branchRefsByCommitHash = indexBranchLabels(graph.branches, commits)

        val placedNodes = ArrayList<YggdrasilPlacedNode>(commits.size)
        val placedByHash = HashMap<String, YggdrasilPlacedNode>(commits.size)

        for (row in commits.indices) {
            val commit = commits[row]
            val lane = laneByHash[commit.hash] ?: 0
            val y = topPadding + row * rowSpacing
            val x = rootCorridorX(centerX, y, surfaceY, lane, laneSpacing)
            val isTrunk = lane == 0
            val labels = combineCommitLabels(commit, branchRefsByCommitHash[commit.hash].orEmpty())
            val isHead = commit.hash == headTipHash ||
                (graph.repo.headCommitShort.isNotEmpty() &&
                    graph.repo.headCommitShort != "initial" &&
                    commit.hash.startsWith(graph.repo.headCommitShort))
            val isBranchTip = labels.isNotEmpty() || commit.hash !in referencedAsParent
            val isRoot = commit.parents.isEmpty() || commit.parents.none { commitByHash.containsKey(it) }

            val placed = YggdrasilPlacedNode(
                commit = commit,
                lane = lane,
                rowIndex = row,
                x = x,
                y = y,
                isTrunk = isTrunk,
                isHead = isHead,
                isBranchTip = isBranchTip,
                isRoot = isRoot,
                branchLabels = labels
            )
            placedNodes.add(placed)
            placedByHash[commit.hash] = placed
        }

        val placedEdges = ArrayList<YggdrasilPlacedEdge>(commits.size)
        for (node in placedNodes) {
            val parents = node.commit.parents
            for (pIdx in parents.indices) {
                val parentNode = placedByHash[parents[pIdx]] ?: continue
                val isTrunkEdge = node.lane == 0 && parentNode.lane == 0
                val isMergeEdge = pIdx > 0
                placedEdges.add(
                    YggdrasilPlacedEdge(
                        fromHash = node.commit.hash,
                        toHash = parentNode.commit.hash,
                        fromX = node.x,
                        fromY = node.y,
                        toX = parentNode.x,
                        toY = parentNode.y,
                        fromLane = node.lane,
                        toLane = parentNode.lane,
                        isTrunkEdge = isTrunkEdge,
                        isMergeEdge = isMergeEdge
                    )
                )
            }
        }

        val treeConnectors = buildTreeConnectors(
            placedNodes = placedNodes,
            referencedAsParent = referencedAsParent,
            centerX = centerX,
            surfaceY = surfaceY
        )

        return YggdrasilLayout(
            nodes = placedNodes,
            edges = placedEdges,
            treeConnectors = treeConnectors,
            minLane = minLane,
            maxLane = maxLane,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            centerX = centerX,
            surfaceY = surfaceY,
            laneSpacing = laneSpacing,
            trunkCount = trunkHashes.size,
            branchLaneCount = distinctBranchLanes.size,
            truncated = graph.truncated
        )
    }

    private fun buildTreeConnectors(
        placedNodes: List<YggdrasilPlacedNode>,
        referencedAsParent: Set<String>,
        centerX: Float,
        surfaceY: Float
    ): List<YggdrasilTreeConnector> {
        val connectors = ArrayList<YggdrasilTreeConnector>()
        val topTrunkNode = placedNodes.firstOrNull { it.lane == 0 }
        if (topTrunkNode != null) {
            connectors.add(
                YggdrasilTreeConnector(
                    nodeHash = topTrunkNode.commit.hash,
                    lane = 0,
                    treeAnchorX = centerX,
                    treeAnchorY = surfaceY,
                    nodeX = topTrunkNode.x,
                    nodeY = topTrunkNode.y,
                    isTrunkConnector = true,
                    branchLabels = topTrunkNode.branchLabels
                )
            )
        }

        val openBranchTips = placedNodes.filter {
            it.lane != 0 && it.commit.hash !in referencedAsParent
        }
        val leftTips = openBranchTips.filter { it.lane < 0 }.sortedByDescending { it.lane }
        val rightTips = openBranchTips.filter { it.lane > 0 }.sortedBy { it.lane }

        val leftStep = if (leftTips.size > 1) minOf(14f, 52f / (leftTips.size - 1)) else 0f
        for ((idx, tip) in leftTips.withIndex()) {
            val collarOffset = 28f + idx * leftStep
            connectors.add(
                YggdrasilTreeConnector(
                    nodeHash = tip.commit.hash,
                    lane = tip.lane,
                    treeAnchorX = centerX - collarOffset,
                    treeAnchorY = surfaceY + 6f,
                    nodeX = tip.x,
                    nodeY = tip.y,
                    isTrunkConnector = false,
                    branchLabels = tip.branchLabels
                )
            )
        }

        val rightStep = if (rightTips.size > 1) minOf(14f, 52f / (rightTips.size - 1)) else 0f
        for ((idx, tip) in rightTips.withIndex()) {
            val collarOffset = 28f + idx * rightStep
            connectors.add(
                YggdrasilTreeConnector(
                    nodeHash = tip.commit.hash,
                    lane = tip.lane,
                    treeAnchorX = centerX + collarOffset,
                    treeAnchorY = surfaceY + 6f,
                    nodeX = tip.x,
                    nodeY = tip.y,
                    isTrunkConnector = false,
                    branchLabels = tip.branchLabels
                )
            )
        }

        return connectors
    }

    private fun resolveTrunkTipHash(
        graph: GitRepoGraph,
        commits: List<GitCommitNode>,
        commitByHash: Map<String, GitCommitNode>
    ): String {
        val defaultBranch = graph.branches.firstOrNull { it.isDefault && !it.isRemote }
            ?: graph.branches.firstOrNull { it.isDefault }
        val headBranch = graph.branches.firstOrNull { it.isHead }
        val candidates = listOfNotNull(defaultBranch?.tipHash, headBranch?.tipHash)
        for (tip in candidates) {
            val exact = commitByHash[tip]
            if (exact != null) return exact.hash
            val prefixMatch = commits.firstOrNull { it.hash.startsWith(tip) }
            if (prefixMatch != null) return prefixMatch.hash
        }
        return commits.first().hash
    }

    private fun resolveHeadCommitHash(
        graph: GitRepoGraph,
        commits: List<GitCommitNode>,
        commitByHash: Map<String, GitCommitNode>
    ): String? {
        val headTip = graph.branches.firstOrNull { it.isHead }?.tipHash
        if (headTip != null) {
            commitByHash[headTip]?.let { return it.hash }
            commits.firstOrNull { it.hash.startsWith(headTip) }?.let { return it.hash }
        }
        val shortHead = graph.repo.headCommitShort
        if (shortHead.isNotEmpty() && shortHead != "initial") {
            commits.firstOrNull { it.hash.startsWith(shortHead) }?.let { return it.hash }
        }
        return null
    }

    private fun traceFirstParentChain(
        tipHash: String,
        commitByHash: Map<String, GitCommitNode>
    ): Set<String> {
        val trunk = HashSet<String>()
        var cursor: String? = tipHash
        while (cursor != null) {
            val node = commitByHash[cursor] ?: break
            if (!trunk.add(node.hash)) break
            cursor = node.parents.firstOrNull()
        }
        return trunk
    }

    private fun pickUnusedAlternatingLane(
        laneBusyUntilRow: Map<Int, Int>
    ): Int {
        var step = 1
        while (step <= 256) {
            val rightCandidate = step
            if (!laneBusyUntilRow.containsKey(rightCandidate)) {
                return rightCandidate
            }
            val leftCandidate = -step
            if (!laneBusyUntilRow.containsKey(leftCandidate)) {
                return leftCandidate
            }
            step++
        }
        return step
    }

    private fun pickFreeAlternatingLane(
        row: Int,
        laneBusyUntilRow: Map<Int, Int>
    ): Int {
        var step = 1
        while (step <= 256) {
            val rightCandidate = step
            if ((laneBusyUntilRow[rightCandidate] ?: -1) < row) {
                return rightCandidate
            }
            val leftCandidate = -step
            if ((laneBusyUntilRow[leftCandidate] ?: -1) < row) {
                return leftCandidate
            }
            step++
        }
        return step
    }

    private fun indexBranchLabels(
        branches: List<GitBranchRef>,
        commits: List<GitCommitNode>
    ): Map<String, List<String>> {
        if (branches.isEmpty() || commits.isEmpty()) return emptyMap()
        val result = HashMap<String, MutableList<String>>()
        for (branch in branches) {
            val matchedCommit = commits.firstOrNull {
                it.hash == branch.tipHash || it.hash.startsWith(branch.tipHash)
            } ?: continue
            val list = result.getOrPut(matchedCommit.hash) { mutableListOf() }
            if (branch.name !in list) {
                list.add(branch.name)
            }
        }
        return result
    }

    private fun combineCommitLabels(
        commit: GitCommitNode,
        indexedBranchNames: List<String>
    ): List<String> {
        if (indexedBranchNames.isEmpty() && commit.refs.isEmpty()) return emptyList()
        val combined = ArrayList<String>(indexedBranchNames.size + commit.refs.size)
        for (name in indexedBranchNames) {
            if (name !in combined) combined.add(name)
        }
        for (ref in commit.refs) {
            val cleaned = ref.removePrefix("HEAD -> ").trim()
            if (cleaned.isEmpty() || cleaned == "HEAD" || cleaned.endsWith("/HEAD")) continue
            if (cleaned !in combined) combined.add(cleaned)
        }
        return combined
    }
}
