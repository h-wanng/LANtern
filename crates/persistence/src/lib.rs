use anyhow::{bail, Result};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use chrono::Utc;
use protocol::{DeviceCapabilities, MediaInfo};
use rand::RngCore;
use rusqlite::{params, Connection, OptionalExtension};
use sha2::{Digest, Sha256};
use std::path::Path;

pub type PairedDeviceRecord = (String, String, i64, i64);
pub type RevokedDeviceRecord = (String, String, i64, i64, i64);

pub struct Database {
    connection: Connection,
}

impl Database {
    pub fn open(path: impl AsRef<Path>) -> Result<Self> {
        let connection = Connection::open(path)?;
        connection.pragma_update(None, "journal_mode", "WAL")?;
        let database = Self { connection };
        database.migrate()?;
        Ok(database)
    }

    pub fn open_memory() -> Result<Self> {
        let database = Self {
            connection: Connection::open_in_memory()?,
        };
        database.migrate()?;
        Ok(database)
    }

    fn migrate(&self) -> Result<()> {
        self.connection.execute_batch(
            "
            CREATE TABLE IF NOT EXISTS media_item (
                id TEXT PRIMARY KEY,
                path TEXT NOT NULL UNIQUE,
                file_name TEXT NOT NULL,
                size INTEGER NOT NULL,
                modified_at_ms INTEGER NOT NULL,
                container TEXT NOT NULL,
                video_codec TEXT,
                audio_codec TEXT,
                width INTEGER,
                height INTEGER,
                duration_ms INTEGER
            );
            CREATE TABLE IF NOT EXISTS paired_device (
                device_id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                token_hash BLOB NOT NULL,
                created_at_ms INTEGER NOT NULL,
                last_online_at_ms INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS revoked_device (
                device_id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL,
                last_online_at_ms INTEGER NOT NULL,
                revoked_at_ms INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS playback_session (
                session_id TEXT PRIMARY KEY,
                media_id TEXT NOT NULL,
                device_id TEXT NOT NULL,
                mode TEXT NOT NULL,
                status TEXT NOT NULL,
                error TEXT,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS device_capability (
                device_id TEXT PRIMARY KEY,
                revision TEXT NOT NULL,
                schema_version INTEGER NOT NULL,
                capability_json TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS app_setting (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            ",
        )?;
        Ok(())
    }

    pub fn register_device(&self, device_id: &str, name: &str) -> Result<String> {
        if self.is_device_revoked(device_id)? {
            bail!("device authorization was revoked");
        }
        let mut bytes = [0_u8; 32];
        rand::thread_rng().fill_bytes(&mut bytes);
        let token = URL_SAFE_NO_PAD.encode(bytes);
        let token_hash = Sha256::digest(token.as_bytes()).to_vec();
        let now = Utc::now().timestamp_millis();
        self.connection.execute(
            "INSERT INTO paired_device(device_id, name, token_hash, created_at_ms, last_online_at_ms)
             VALUES (?1, ?2, ?3, ?4, ?4)
             ON CONFLICT(device_id) DO UPDATE SET
                name = excluded.name,
                token_hash = excluded.token_hash,
                last_online_at_ms = excluded.last_online_at_ms",
            params![device_id, name, token_hash, now],
        )?;
        Ok(token)
    }

    pub fn authenticate(&self, token: &str) -> Result<String> {
        let hash = Sha256::digest(token.as_bytes()).to_vec();
        let device_id = self
            .connection
            .query_row(
                "SELECT device_id FROM paired_device
                 WHERE token_hash = ?1
                   AND NOT EXISTS (
                       SELECT 1 FROM revoked_device
                       WHERE revoked_device.device_id = paired_device.device_id
                   )",
                params![hash],
                |row| row.get::<_, String>(0),
            )
            .optional()?;
        let Some(device_id) = device_id else {
            bail!("invalid device token");
        };
        self.connection.execute(
            "UPDATE paired_device SET last_online_at_ms = ?1 WHERE device_id = ?2",
            params![Utc::now().timestamp_millis(), device_id],
        )?;
        Ok(device_id)
    }

    pub fn revoke_device(&self, device_id: &str) -> Result<()> {
        let now = Utc::now().timestamp_millis();
        self.connection.execute(
            "INSERT INTO revoked_device(
                device_id, name, created_at_ms, last_online_at_ms, revoked_at_ms
             )
             SELECT device_id, name, created_at_ms, last_online_at_ms, ?2
             FROM paired_device WHERE device_id = ?1
             ON CONFLICT(device_id) DO UPDATE SET
                name = excluded.name,
                created_at_ms = excluded.created_at_ms,
                last_online_at_ms = excluded.last_online_at_ms,
                revoked_at_ms = excluded.revoked_at_ms",
            params![device_id, now],
        )?;
        self.connection.execute(
            "DELETE FROM paired_device WHERE device_id = ?1",
            params![device_id],
        )?;
        self.connection.execute(
            "DELETE FROM device_capability WHERE device_id = ?1",
            params![device_id],
        )?;
        Ok(())
    }

    pub fn save_device_capabilities(
        &self,
        device_id: &str,
        capabilities: &DeviceCapabilities,
    ) -> Result<()> {
        let json = serde_json::to_string(capabilities)?;
        self.connection.execute(
            "INSERT INTO device_capability(
                device_id, revision, schema_version, capability_json, updated_at_ms
             ) VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(device_id) DO UPDATE SET
                revision = excluded.revision,
                schema_version = excluded.schema_version,
                capability_json = excluded.capability_json,
                updated_at_ms = excluded.updated_at_ms",
            params![
                device_id,
                capabilities.revision,
                capabilities.schema_version,
                json,
                Utc::now().timestamp_millis(),
            ],
        )?;
        Ok(())
    }

    pub fn load_device_capabilities(&self, device_id: &str) -> Result<Option<DeviceCapabilities>> {
        let json = self
            .connection
            .query_row(
                "SELECT capability_json FROM device_capability WHERE device_id = ?1",
                params![device_id],
                |row| row.get::<_, String>(0),
            )
            .optional()?;
        json.map(|value| serde_json::from_str(&value).map_err(Into::into))
            .transpose()
    }

    pub fn delete_revoked_device(&self, device_id: &str) -> Result<()> {
        self.connection.execute(
            "DELETE FROM revoked_device WHERE device_id = ?1",
            params![device_id],
        )?;
        Ok(())
    }

    pub fn is_device_revoked(&self, device_id: &str) -> Result<bool> {
        Ok(self
            .connection
            .query_row(
                "SELECT 1 FROM revoked_device WHERE device_id = ?1",
                params![device_id],
                |_| Ok(()),
            )
            .optional()?
            .is_some())
    }

    pub fn revoked_devices(&self) -> Result<Vec<RevokedDeviceRecord>> {
        let mut statement = self.connection.prepare(
            "SELECT device_id, name, created_at_ms, last_online_at_ms, revoked_at_ms
             FROM revoked_device ORDER BY revoked_at_ms DESC",
        )?;
        let rows = statement.query_map([], |row| {
            Ok((
                row.get(0)?,
                row.get(1)?,
                row.get(2)?,
                row.get(3)?,
                row.get(4)?,
            ))
        })?;
        rows.collect::<rusqlite::Result<Vec<_>>>()
            .map_err(Into::into)
    }

    pub fn paired_devices(&self) -> Result<Vec<PairedDeviceRecord>> {
        let mut statement = self.connection.prepare(
            "SELECT device_id, name, created_at_ms, last_online_at_ms
             FROM paired_device
             WHERE NOT EXISTS (
                 SELECT 1 FROM revoked_device
                 WHERE revoked_device.device_id = paired_device.device_id
             )
             ORDER BY last_online_at_ms DESC",
        )?;
        let rows = statement.query_map([], |row| {
            Ok((row.get(0)?, row.get(1)?, row.get(2)?, row.get(3)?))
        })?;
        rows.collect::<rusqlite::Result<Vec<_>>>()
            .map_err(Into::into)
    }

    pub fn replace_media(&self, items: &[MediaInfo]) -> Result<()> {
        self.connection.execute("DELETE FROM media_item", [])?;
        let mut statement = self.connection.prepare(
            "INSERT INTO media_item(
                id, path, file_name, size, modified_at_ms, container,
                video_codec, audio_codec, width, height, duration_ms
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)",
        )?;
        for item in items {
            statement.execute(params![
                item.id.to_string(),
                item.path,
                item.file_name,
                item.size as i64,
                item.modified_at_ms,
                item.container,
                item.video_codec,
                item.audio_codec,
                item.width.map(i64::from),
                item.height.map(i64::from),
                item.duration_ms.map(|value| value as i64),
            ])?;
        }
        Ok(())
    }

    pub fn load_media(&self) -> Result<Vec<MediaInfo>> {
        type StoredMedia = (
            String,
            String,
            String,
            i64,
            i64,
            String,
            Option<String>,
            Option<String>,
            Option<i64>,
            Option<i64>,
            Option<i64>,
        );
        let mut statement = self.connection.prepare(
            "SELECT id, path, file_name, size, modified_at_ms, container,
                    video_codec, audio_codec, width, height, duration_ms
             FROM media_item ORDER BY file_name",
        )?;
        let rows = statement.query_map([], |row| {
            Ok((
                row.get(0)?,
                row.get(1)?,
                row.get(2)?,
                row.get(3)?,
                row.get(4)?,
                row.get(5)?,
                row.get(6)?,
                row.get(7)?,
                row.get(8)?,
                row.get(9)?,
                row.get(10)?,
            ))
        })?;
        rows.collect::<rusqlite::Result<Vec<StoredMedia>>>()?
            .into_iter()
            .map(
                |(
                    id,
                    path,
                    file_name,
                    size,
                    modified_at_ms,
                    container,
                    video_codec,
                    audio_codec,
                    width,
                    height,
                    duration_ms,
                )| {
                    Ok(MediaInfo {
                        id: uuid::Uuid::parse_str(&id)?,
                        path,
                        file_name,
                        size: size as u64,
                        modified_at_ms,
                        container,
                        video_codec,
                        audio_codec,
                        width: width.map(|value| value as u32),
                        height: height.map(|value| value as u32),
                        duration_ms: duration_ms.map(|value| value as u64),
                    })
                },
            )
            .collect()
    }

    pub fn set_shared_root(&self, path: &str) -> Result<()> {
        self.connection.execute(
            "INSERT INTO app_setting(key, value) VALUES ('shared_root', ?1)
             ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![path],
        )?;
        Ok(())
    }

    pub fn shared_root(&self) -> Result<Option<String>> {
        self.connection
            .query_row(
                "SELECT value FROM app_setting WHERE key = 'shared_root'",
                [],
                |row| row.get(0),
            )
            .optional()
            .map_err(Into::into)
    }

    pub fn server_id(&self) -> Result<uuid::Uuid> {
        if let Some(value) = self
            .connection
            .query_row(
                "SELECT value FROM app_setting WHERE key = 'server_id'",
                [],
                |row| row.get::<_, String>(0),
            )
            .optional()?
        {
            return Ok(uuid::Uuid::parse_str(&value)?);
        }
        let id = uuid::Uuid::new_v4();
        self.connection.execute(
            "INSERT INTO app_setting(key, value) VALUES ('server_id', ?1)",
            params![id.to_string()],
        )?;
        Ok(id)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn capabilities() -> DeviceCapabilities {
        DeviceCapabilities {
            schema_version: 1,
            revision: "revision-1".into(),
            client: None,
            container_mime_types: vec!["video/mp4".into()],
            video_mime_types: vec!["video/avc".into(), "video/hevc".into()],
            audio_mime_types: vec!["audio/mp4a-latm".into()],
            video_decoders: vec![],
            audio_decoders: vec![],
            max_width: 3840,
            max_height: 2160,
            supports_hls_mpeg_ts: true,
            supports_hls_fmp4: true,
        }
    }

    #[test]
    fn stores_only_hash_and_revokes_tokens() {
        let database = Database::open_memory().unwrap();
        let token = database.register_device("tv-1", "Living Room").unwrap();
        assert_eq!(database.authenticate(&token).unwrap(), "tv-1");
        database.revoke_device("tv-1").unwrap();
        assert!(database.authenticate(&token).is_err());
        assert!(database.register_device("tv-1", "Living Room").is_err());
        assert_eq!(database.revoked_devices().unwrap().len(), 1);
        database.delete_revoked_device("tv-1").unwrap();
        let replacement = database.register_device("tv-1", "Living Room").unwrap();
        assert_eq!(database.authenticate(&replacement).unwrap(), "tv-1");
    }

    #[test]
    fn persists_media_and_shared_root() {
        let database = Database::open_memory().unwrap();
        let item = MediaInfo {
            id: uuid::Uuid::new_v4(),
            path: "/video/demo.mp4".into(),
            file_name: "demo.mp4".into(),
            size: 42,
            modified_at_ms: 7,
            container: "mp4".into(),
            video_codec: Some("h264".into()),
            audio_codec: Some("aac".into()),
            width: Some(1920),
            height: Some(1080),
            duration_ms: Some(1_000),
        };
        database.replace_media(std::slice::from_ref(&item)).unwrap();
        database.set_shared_root("/video").unwrap();
        assert_eq!(database.load_media().unwrap(), vec![item]);
        assert_eq!(database.shared_root().unwrap().as_deref(), Some("/video"));
        assert_eq!(database.server_id().unwrap(), database.server_id().unwrap());
    }

    #[test]
    fn persists_capabilities_and_removes_them_when_revoked() {
        let database = Database::open_memory().unwrap();
        database.register_device("tv-1", "Living Room").unwrap();
        let expected = capabilities();
        database
            .save_device_capabilities("tv-1", &expected)
            .unwrap();
        assert_eq!(
            database.load_device_capabilities("tv-1").unwrap(),
            Some(expected)
        );
        database.revoke_device("tv-1").unwrap();
        assert_eq!(database.load_device_capabilities("tv-1").unwrap(), None);
    }
}
