package com.roxymayford.roxterm.domain.model

/**
 * Status operasional agen di dalam sesi tmux jarak jauh.
 */
enum class AgentStatus {
    IDLE,
    WORKING,
    WAITING_APPROVAL,
    ERROR,
    OFFLINE
}
