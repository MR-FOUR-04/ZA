package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class BackupAnimeSource(
    @ProtoNumber(1) var name: String = "",
    @ProtoNumber(2) var sourceId: Long,
)

// The legacy BrokenBackupAnimeSource model (@ProtoNumber(0) name / @ProtoNumber(1) sourceId,
// formerly carried in Backup field 102) was removed: protobuf field number 0 has been
// rejected by kotlinx-serialization since 1.7.2, and the model was unreferenced — Backup
// fields 100/102 stay reserved and are skipped as unknown fields when decoding old backups,
// exactly as before this removal.
