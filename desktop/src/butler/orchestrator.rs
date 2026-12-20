//! Mesin status orkestrator tugas Butler: memantau perubahan status sesi `tmux` agen
//! (`Working -> Idle` memicu konfirmasi selesai, `WaitingApproval` memberi peringatan) dan
//! otomatis mengirimkan tugas antrean (`Queued`) berikutnya ketika agen kembali `Idle`.

use std::collections::{HashMap, HashSet};

use crate::shell_escape::sanitize_tmux_literal;
use crate::ssh::tmux::{AgentSession, AgentStatus};

use super::{ButlerTaskStatus, ButlerTodoItem, resolve_agent_prompt};

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct AutoDispatch {
    pub item_id: String,
    pub session_name: String,
    pub payload: String,
}

#[derive(Default, Debug)]
pub struct OrchestratorTick {
    pub changed_ids: Vec<String>,
    pub toasts: Vec<(String, bool)>,
    pub auto_dispatches: Vec<AutoDispatch>,
}

pub fn next_queue_position(todos: &[ButlerTodoItem], agent: &str) -> i32 {
    let max_pos = todos
        .iter()
        .filter(|t| {
            !t.completed
                && t.linked_agent.as_deref() == Some(agent)
                && t.task_status == ButlerTaskStatus::Queued
        })
        .filter_map(|t| t.queue_position)
        .max()
        .unwrap_or(0);
    max_pos + 1
}

pub fn is_agent_busy(
    todos: &[ButlerTodoItem],
    sessions: &[AgentSession],
    agent: &str,
    exclude_id: &str,
) -> bool {
    let session_busy = sessions.iter().any(|s| {
        s.session_name == agent
            && matches!(s.status, AgentStatus::Working | AgentStatus::WaitingApproval)
    });
    if session_busy {
        return true;
    }
    todos.iter().any(|t| {
        t.id != exclude_id
            && !t.completed
            && t.linked_agent.as_deref() == Some(agent)
            && matches!(
                t.task_status,
                ButlerTaskStatus::InProgress | ButlerTaskStatus::WaitingApproval
            )
    })
}

/// Menyelaraskan siklus status tugas tertaut terhadap potret status sesi `tmux` terbaru.
pub fn reconcile_with_sessions(
    todos: &mut [ButlerTodoItem],
    sessions: &[AgentSession],
    now_ms: i64,
) -> OrchestratorTick {
    let mut tick = OrchestratorTick::default();
    let status_map: HashMap<&str, AgentStatus> = sessions
        .iter()
        .map(|s| (s.session_name.as_str(), s.status))
        .collect();

    for item in todos.iter_mut() {
        if item.completed {
            continue;
        }
        let Some(agent) = item.linked_agent.as_deref() else { continue };
        let Some(&agent_status) = status_map.get(agent) else { continue };

        if !matches!(
            item.task_status,
            ButlerTaskStatus::InProgress | ButlerTaskStatus::WaitingApproval
        ) {
            continue;
        }

        match agent_status {
            AgentStatus::Working => {
                if !item.agent_observed_working || item.task_status != ButlerTaskStatus::InProgress {
                    item.agent_observed_working = true;
                    item.task_status = ButlerTaskStatus::InProgress;
                    item.updated_at_epoch_ms = now_ms;
                    tick.changed_ids.push(item.id.clone());
                }
            }
            AgentStatus::WaitingApproval => {
                if item.task_status != ButlerTaskStatus::WaitingApproval {
                    item.task_status = ButlerTaskStatus::WaitingApproval;
                    item.updated_at_epoch_ms = now_ms;
                    tick.changed_ids.push(item.id.clone());
                    tick.toasts.push((
                        format!("Agent @{agent} butuh izin untuk '{}'", item.title),
                        true,
                    ));
                }
            }
            AgentStatus::Idle => {
                if item.agent_observed_working {
                    item.task_status = ButlerTaskStatus::AwaitingConfirm;
                    item.updated_at_epoch_ms = now_ms;
                    tick.changed_ids.push(item.id.clone());
                    tick.toasts.push((
                        format!("Agent @{agent} selesai mengerjakan '{}'. Konfirmasi di Butler?", item.title),
                        false,
                    ));
                }
            }
            AgentStatus::Error => {}
        }
    }

    // Kumpulkan agen yang sudah memiliki tugas aktif.
    let busy_agents: HashSet<String> = todos
        .iter()
        .filter(|t| {
            !t.completed
                && matches!(
                    t.task_status,
                    ButlerTaskStatus::InProgress | ButlerTaskStatus::WaitingApproval
                )
        })
        .filter_map(|t| t.linked_agent.clone())
        .collect();

    for session in sessions {
        if session.status != AgentStatus::Idle || busy_agents.contains(&session.session_name) {
            continue;
        }
        let next_idx = todos
            .iter()
            .enumerate()
            .filter(|(_, t)| {
                !t.completed
                    && t.linked_agent.as_deref() == Some(session.session_name.as_str())
                    && t.task_status == ButlerTaskStatus::Queued
            })
            .min_by_key(|(_, t)| (t.queue_position.unwrap_or(i32::MAX), t.created_at_epoch_ms))
            .map(|(i, _)| i);

        if let Some(idx) = next_idx {
            let payload = sanitize_tmux_literal(&resolve_agent_prompt(&todos[idx]), 4096);
            if payload.is_empty() {
                continue;
            }
            todos[idx].task_status = ButlerTaskStatus::InProgress;
            todos[idx].dispatched_at_epoch_ms = Some(now_ms);
            todos[idx].queue_position = None;
            todos[idx].agent_observed_working = false;
            todos[idx].updated_at_epoch_ms = now_ms;
            let item_id = todos[idx].id.clone();
            tick.changed_ids.push(item_id.clone());
            tick.auto_dispatches.push(AutoDispatch {
                item_id,
                session_name: session.session_name.clone(),
                payload,
            });
        }
    }

    tick
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mk_session(name: &str, status: AgentStatus) -> AgentSession {
        AgentSession {
            session_name: name.into(),
            window_count: 1,
            attached_clients: 0,
            last_activity_epoch_s: 0,
            current_command: "claude".into(),
            status,
            last_line_snippet: String::new(),
            current_path: "/home/ubuntu".into(),
        }
    }

    #[test]
    fn transitions_working_to_awaiting_confirm_and_auto_dispatches_queue() {
        let mut todos = vec![
            ButlerTodoItem {
                id: "active".into(),
                title: "Refactor auth".into(),
                linked_agent: Some("sloth".into()),
                task_status: ButlerTaskStatus::InProgress,
                ..Default::default()
            },
            ButlerTodoItem {
                id: "next".into(),
                title: "Run tests".into(),
                notes: "cargo test".into(),
                linked_agent: Some("sloth".into()),
                task_status: ButlerTaskStatus::Queued,
                queue_position: Some(1),
                ..Default::default()
            },
        ];

        // 1. Agent teramati Working
        let t1 = reconcile_with_sessions(&mut todos, &[mk_session("sloth", AgentStatus::Working)], 100);
        assert!(todos[0].agent_observed_working);
        assert!(t1.auto_dispatches.is_empty());

        // 2. Agent butuh izin -> WaitingApproval
        let t2 = reconcile_with_sessions(
            &mut todos,
            &[mk_session("sloth", AgentStatus::WaitingApproval)],
            200,
        );
        assert_eq!(todos[0].task_status, ButlerTaskStatus::WaitingApproval);
        assert_eq!(t2.toasts.len(), 1);

        // 3. Agent kembali Idle -> AwaitingConfirm + antrean berikutnya langsung di-dispatch!
        let t3 = reconcile_with_sessions(&mut todos, &[mk_session("sloth", AgentStatus::Idle)], 300);
        assert_eq!(todos[0].task_status, ButlerTaskStatus::AwaitingConfirm);
        assert_eq!(todos[1].task_status, ButlerTaskStatus::InProgress);
        assert_eq!(t3.auto_dispatches.len(), 1);
        assert_eq!(t3.auto_dispatches[0].payload, "Run tests: cargo test");
    }
}
