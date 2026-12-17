package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionStore
import tachiyomi.data.Database
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaExtensionStoreRestorer(
    private val database: Database = Injekt.get(),
) {
    suspend operator fun invoke(
        backupStore: BackupExtensionStore,
    ) {
        database.extension_storeQueries.upsert(
            indexUrl = backupStore.indexUrl,
            name = backupStore.name,
            badgeLabel = backupStore.badgeLabel ?: backupStore.name,
            signingKey = backupStore.signingKey,
            contactWebsite = backupStore.contactWebsite,
            contactDiscord = backupStore.contactDiscord,
            isLegacy = backupStore.isLegacy ?: true,
            extensionListUrl = backupStore.extensionListUrl,
            iconUrl = null,
        )
    }

    /** Converts a pre-upgrade backup repo entry into a legacy store. */
    suspend fun restoreLegacyRepo(backupRepo: BackupExtensionRepos) {
        database.extension_storeQueries.upsert(
            indexUrl = backupRepo.baseUrl + "/repo.json",
            name = backupRepo.name,
            badgeLabel = backupRepo.shortName ?: backupRepo.name,
            signingKey = backupRepo.signingKeyFingerprint,
            contactWebsite = backupRepo.website,
            contactDiscord = null,
            isLegacy = true,
            extensionListUrl = null,
            iconUrl = null,
        )
    }
}
