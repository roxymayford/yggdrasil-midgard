//! Persistensi lokal SQLite (`rusqlite`) untuk daftar To-Do, statistik gamifikasi,
//! pengaturan daily briefing, dan timestamp sinkronisasi server Butler.

use std::fs;
use std::path::PathBuf;

use directories::ProjectDirs;
use rusqlite::{Connection, OptionalExtension, params};

use super::{ButlerDailyBriefingSettings, ButlerGamificationStats, ButlerTodoItem};

pub struct ButlerStore {
    conn: Connection,
}

impl ButlerStore {
    pub fn open_default() -> Result<Self, String> {
        let dir = ProjectDirs::from("com.roxymayford", "roxterm", "Yggdrasil")
            .map(|p| p.config_dir().to_path_buf())
            .unwrap_or_else(|| PathBuf::from(".yggdrasil"));
        fs::create_dir_all(&dir).map_err(|e| format!("Gagal membuat folder data Butler: {e}"))?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = fs::set_permissions(&dir, fs::Permissions::from_mode(0o700));
        }
        let db_path = dir.join("butler.db");
        let conn = Connection::open(&db_path)
            .map_err(|e| format!("Gagal membuka database Butler: {e}"))?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = fs::set_permissions(&db_path, fs::Permissions::from_mode(0o600));
        }
        let store = Self { conn };
        store.init_schema()?;
        Ok(store)
    }

    #[cfg(test)]
    pub fn open_in_memory() -> Result<Self, String> {
        let conn = Connection::open_in_memory()
            .map_err(|e| format!("Gagal membuka SQLite memori: {e}"))?;
        let store = Self { conn };
        store.init_schema()?;
        Ok(store)
    }

    fn init_schema(&self) -> Result<(), String> {
        self.conn
            .execute_batch(
                "CREATE TABLE IF NOT EXISTS butler_todos (
                    id TEXT PRIMARY KEY,
                    updated_at INTEGER NOT NULL,
                    completed INTEGER NOT NULL,
                    item_json TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS butler_meta (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                );",
            )
            .map_err(|e| format!("Gagal inisialisasi skema Butler SQLite: {e}"))
    }

    pub fn load_all(
        &self,
    ) -> (
        Vec<ButlerTodoItem>,
        ButlerGamificationStats,
        ButlerDailyBriefingSettings,
        i64,
    ) {
        let mut items = Vec::new();
        if let Ok(mut stmt) = self
            .conn
            .prepare("SELECT item_json FROM butler_todos ORDER BY updated_at DESC")
            && let Ok(rows) = stmt.query_map([], |row| row.get::<_, String>(0))
        {
            for json in rows.flatten() {
                if let Ok(item) = serde_json::from_str::<ButlerTodoItem>(&json) {
                    items.push(item);
                }
            }
        }

        let stats = self
            .get_meta("stats")
            .and_then(|s| serde_json::from_str::<ButlerGamificationStats>(&s).ok())
            .unwrap_or_default();
        let briefing = self
            .get_meta("briefing")
            .and_then(|s| serde_json::from_str::<ButlerDailyBriefingSettings>(&s).ok())
            .unwrap_or_default();
        let last_sync = self
            .get_meta("last_sync_ms")
            .and_then(|s| s.parse::<i64>().ok())
            .unwrap_or(0);

        (items, stats, briefing, last_sync)
    }

    fn get_meta(&self, key: &str) -> Option<String> {
        self.conn
            .query_row(
                "SELECT value FROM butler_meta WHERE key = ?1",
                params![key],
                |row| row.get(0),
            )
            .optional()
            .ok()
            .flatten()
    }

    fn set_meta(&self, key: &str, value: &str) -> Result<(), String> {
        self.conn
            .execute(
                "INSERT INTO butler_meta (key, value) VALUES (?1, ?2)
                 ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                params![key, value],
            )
            .map_err(|e| format!("Gagal menyimpan metadata Butler '{key}': {e}"))?;
        Ok(())
    }

    pub fn upsert_item(&self, item: &ButlerTodoItem) -> Result<(), String> {
        let json = serde_json::to_string(item)
            .map_err(|e| format!("Gagal serialisasi item Butler: {e}"))?;
        self.conn
            .execute(
                "INSERT INTO butler_todos (id, updated_at, completed, item_json)
                 VALUES (?1, ?2, ?3, ?4)
                 ON CONFLICT(id) DO UPDATE SET
                   updated_at = excluded.updated_at,
                   completed = excluded.completed,
                   item_json = excluded.item_json",
                params![item.id, item.updated_at_epoch_ms, i32::from(item.completed), json],
            )
            .map_err(|e| format!("Gagal menyimpan To-Do ke SQLite: {e}"))?;
        Ok(())
    }

    pub fn delete_item(&self, id: &str) -> Result<(), String> {
        self.conn
            .execute("DELETE FROM butler_todos WHERE id = ?1", params![id])
            .map_err(|e| format!("Gagal menghapus To-Do: {e}"))?;
        Ok(())
    }

    pub fn save_stats(&self, stats: &ButlerGamificationStats) -> Result<(), String> {
        let json = serde_json::to_string(stats)
            .map_err(|e| format!("Gagal serialisasi statistik Butler: {e}"))?;
        self.set_meta("stats", &json)
    }

    pub fn save_briefing(&self, settings: &ButlerDailyBriefingSettings) -> Result<(), String> {
        let json = serde_json::to_string(settings)
            .map_err(|e| format!("Gagal serialisasi pengaturan briefing: {e}"))?;
        self.set_meta("briefing", &json)
    }

    pub fn set_last_sync(&self, epoch_ms: i64) -> Result<(), String> {
        self.set_meta("last_sync_ms", &epoch_ms.to_string())
    }

    /// Mengganti seluruh isi lokal dalam satu transaksi atomik (dipakai setelah sync server/impor JSON).
    pub fn replace_all(
        &mut self,
        items: &[ButlerTodoItem],
        stats: &ButlerGamificationStats,
        briefing: &ButlerDailyBriefingSettings,
    ) -> Result<(), String> {
        let tx = self
            .conn
            .transaction()
            .map_err(|e| format!("Gagal memulai transaksi Butler SQLite: {e}"))?;
        tx.execute("DELETE FROM butler_todos", [])
            .map_err(|e| format!("Gagal mengosongkan tabel Butler: {e}"))?;
        {
            let mut stmt = tx
                .prepare(
                    "INSERT INTO butler_todos (id, updated_at, completed, item_json) VALUES (?1, ?2, ?3, ?4)",
                )
                .map_err(|e| format!("Gagal menyiapkan insert Butler: {e}"))?;
            for item in items {
                let json = serde_json::to_string(item)
                    .map_err(|e| format!("Gagal serialisasi item Butler: {e}"))?;
                stmt.execute(params![
                    item.id,
                    item.updated_at_epoch_ms,
                    i32::from(item.completed),
                    json
                ])
                .map_err(|e| format!("Gagal menyisipkan item Butler: {e}"))?;
            }
        }
        let stats_json = serde_json::to_string(stats)
            .map_err(|e| format!("Gagal serialisasi statistik Butler: {e}"))?;
        let briefing_json = serde_json::to_string(briefing)
            .map_err(|e| format!("Gagal serialisasi briefing Butler: {e}"))?;
        tx.execute(
            "INSERT INTO butler_meta (key, value) VALUES ('stats', ?1)
             ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![stats_json],
        )
        .map_err(|e| format!("Gagal memperbarui statistik Butler: {e}"))?;
        tx.execute(
            "INSERT INTO butler_meta (key, value) VALUES ('briefing', ?1)
             ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![briefing_json],
        )
        .map_err(|e| format!("Gagal memperbarui briefing Butler: {e}"))?;
        tx.commit()
            .map_err(|e| format!("Gagal commit transaksi Butler SQLite: {e}"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::butler::TodoPriority;

    #[test]
    fn sqlite_crud_and_atomic_replace_all() {
        let mut store = ButlerStore::open_in_memory().unwrap();
        let item = ButlerTodoItem {
            id: "todo-1".into(),
            title: "Siapkan backup".into(),
            priority: TodoPriority::High,
            updated_at_epoch_ms: 100,
            ..Default::default()
        };
        store.upsert_item(&item).unwrap();
        store
            .save_stats(&ButlerGamificationStats { total_xp: 75, total_gems: 15, ..Default::default() })
            .unwrap();
        store.set_last_sync(999).unwrap();

        let (items, stats, _, sync_ms) = store.load_all();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].title, "Siapkan backup");
        assert_eq!(stats.total_xp, 75);
        assert_eq!(sync_ms, 999);

        let replaced = ButlerTodoItem { id: "todo-2".into(), title: "Baru".into(), ..Default::default() };
        store
            .replace_all(
                &[replaced],
                &ButlerGamificationStats { total_xp: 200, ..Default::default() },
                &ButlerDailyBriefingSettings::default(),
            )
            .unwrap();
        let (items2, stats2, _, _) = store.load_all();
        assert_eq!(items2.len(), 1);
        assert_eq!(items2[0].id, "todo-2");
        assert_eq!(stats2.total_xp, 200);

        store.delete_item("todo-2").unwrap();
        assert!(store.load_all().0.is_empty());
    }
}
