package tachiyomi.domain.backend

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.SyncProgress
import tachiyomi.domain.backend.model.VerseAuthLogic
import tachiyomi.domain.backend.model.VerseSyncLogic
import tachiyomi.domain.backend.model.VerseWorkKey

class VerseSyncLogicTest {

    private fun entry(
        sourceId: String = "1",
        url: String = "/solo",
        title: String = "Solo Leveling",
        updatedAt: Long = 100,
        deleted: Boolean = false,
        number: Double = 12.0,
        status: String = SyncLibraryEntry.STATUS_READING,
        position: Double = 3.0,
    ) = SyncLibraryEntry(
        sourceId = sourceId,
        url = url,
        title = title,
        type = SyncLibraryEntry.TYPE_MANGA,
        status = status,
        progress = SyncProgress(number = number, position = position),
        anilistId = 105398,
        deleted = deleted,
        updatedAt = updatedAt,
    )

    @Test
    fun `incoming wins only when strictly newer`() {
        VerseSyncLogic.incomingWins(101, 100) shouldBe true
        VerseSyncLogic.incomingWins(100, 100) shouldBe false
        VerseSyncLogic.incomingWins(99, 100) shouldBe false
        VerseSyncLogic.incomingWins(1, null) shouldBe true
    }

    @Test
    fun `tie-break lets the server copy win ties with different payloads only`() {
        val local = entry(updatedAt = 200, number = 15.0)
        // Tie + different payload: server (incoming) wins.
        VerseSyncLogic.incomingWinsTieBreak(entry(updatedAt = 200, number = 20.0), local) shouldBe true
        // Tie + same payload: no-op.
        VerseSyncLogic.incomingWinsTieBreak(entry(updatedAt = 200, number = 15.0), local) shouldBe false
        // Newer wins, older loses, absent stored wins.
        VerseSyncLogic.incomingWinsTieBreak(entry(updatedAt = 201, number = 15.0), local) shouldBe true
        VerseSyncLogic.incomingWinsTieBreak(entry(updatedAt = 199, number = 20.0), local) shouldBe false
        VerseSyncLogic.incomingWinsTieBreak(entry(updatedAt = 1), null) shouldBe true
    }

    @Test
    fun `pull-apply converges a same-millisecond tie to the server copy`() {
        // Critic P-M: server holds P_s@t2, this device edited to P_h@t2
        // offline, snapshot still holds the pre-edit state.
        val known = entry(updatedAt = 100, number = 12.0)
        val local = entry(updatedAt = 200, number = 15.0)
        val server = entry(updatedAt = 200, number = 20.0)
        VerseSyncLogic.shouldApplyServerEntry(server, local, known) shouldBe true
        // Tie + same payload remains a no-op.
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = 200, number = 15.0),
            local,
            known,
        ) shouldBe false
    }

    @Test
    fun `pull-apply is not blinded by a fast-clock local stamp after clamping`() {
        // Critic P-N: our push was clamped to S=1000 in the snapshot,
        // but the local history stamp is still F=S+1h. Another
        // device's edit at S+60s must apply: the local payload matches
        // the snapshot (no unsynced edit), so LWW runs against the
        // snapshot stamp, not F.
        val known = entry(updatedAt = 1000, number = 12.0)
        val local = entry(updatedAt = 1000 + 3_600_000, number = 12.0)
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = 1060, number = 20.0),
            local,
            known,
        ) shouldBe true
        // A stale server entry older than the snapshot still loses.
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = 900, number = 20.0),
            local,
            known,
        ) shouldBe false
    }

    @Test
    fun `pull-apply keeps a genuinely newer unsynced local edit`() {
        val known = entry(updatedAt = 1000, number = 12.0)
        val local = entry(updatedAt = 3000, number = 30.0)
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = 2000, number = 20.0),
            local,
            known,
        ) shouldBe false
        // No local row: server applies unless the snapshot is newer.
        VerseSyncLogic.shouldApplyServerEntry(entry(updatedAt = 2000), null, known) shouldBe true
        VerseSyncLogic.shouldApplyServerEntry(entry(updatedAt = 500), null, known) shouldBe false
        VerseSyncLogic.shouldApplyServerEntry(entry(updatedAt = 500), null, null) shouldBe true
    }

    @Test
    fun `pull-apply preserves a local unfavorite newer than a server edit`() {
        // Critic K3 (Wave 0b fix3): the snapshot holds the entry
        // @3000, the user unfavorites @5000, another device edits
        // @4000. The local entry carries deleted=true (the manager's
        // localEntryFor is favorite-aware), so the unfavorite
        // registers as an unsynced edit and LWW runs against the
        // unfavorite stamp: the older server edit must not resurrect
        // the entry.
        val known = entry(updatedAt = 3000, number = 12.0)
        val localUnfavorite = entry(updatedAt = 5000, number = 12.0, deleted = true)
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = 4000, number = 13.0),
            localUnfavorite,
            known,
        ) shouldBe false
        // Converse: a server re-favorite newer than the unfavorite applies.
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = 6000, number = 13.0),
            localUnfavorite,
            known,
        ) shouldBe true
        // The pre-fix blind payload (deleted hardcoded false) is what
        // resurrected the entry: it reads as "no unsynced edit", so
        // the older server edit applies against the snapshot stamp.
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = 4000, number = 13.0),
            entry(updatedAt = 5000, number = 12.0, deleted = false),
            known,
        ) shouldBe true
        // With the resurrection blocked, the entry stays out of the
        // favorites snapshot and the push diff emits a tombstone
        // that beats the server edit under strict-newer LWW.
        val tombstones = VerseSyncLogic.diff(
            previous = mapOf(known.key to entry(updatedAt = 4000, number = 13.0)),
            current = emptyMap(),
            nowMs = 6000,
        )
        tombstones.size shouldBe 1
        tombstones[0].deleted shouldBe true
        VerseSyncLogic.incomingWins(tombstones[0].updatedAt, 4000) shouldBe true
    }

    @Test
    fun `furthest-progress re-stamp converges a progress-regression tie`() {
        // Critic K2 (Wave 0b fix3): local progress 20 and the server
        // copy 15 share stamp 200. Applying the server copy cannot
        // un-read chapters, and the push stamp guard blocks re-push
        // at the tied stamp, so the local entry is re-stamped and
        // pushed as a deliberate furthest-progress edit.
        val known = entry(updatedAt = 200, number = 15.0)
        val local = entry(updatedAt = 200, number = 20.0)
        VerseSyncLogic.shouldRestampForFurthestProgress(local, known) shouldBe true

        // The re-stamped push beats the server's strict-newer guard.
        val restamped = local.copy(
            updatedAt = VerseSyncLogic.nextUpdatedAt(known.updatedAt, nowMs = 1000),
        )
        restamped.updatedAt shouldBe 1000
        VerseSyncLogic.incomingWins(restamped.updatedAt, known.updatedAt) shouldBe true

        // After the push applies, the snapshot holds the local
        // payload: the next sync is a no-op (no re-stamp loop, no
        // re-apply of the converged server copy).
        val merged = VerseSyncLogic.mergeApplied(mapOf(known.key to known), listOf(restamped))
        merged[known.key]?.progress?.number shouldBe 20.0
        VerseSyncLogic.samePayload(local, merged.getValue(known.key)) shouldBe true
        VerseSyncLogic.shouldRestampForFurthestProgress(local, merged.getValue(known.key)) shouldBe false
        VerseSyncLogic.shouldApplyServerEntry(restamped, local, merged.getValue(known.key)) shouldBe false
    }

    @Test
    fun `furthest-progress re-stamp guards`() {
        val known = entry(updatedAt = 200, number = 15.0)
        // Progress not strictly ahead: the server-wins apply converges.
        VerseSyncLogic.shouldRestampForFurthestProgress(entry(updatedAt = 200, number = 15.0), known) shouldBe false
        VerseSyncLogic.shouldRestampForFurthestProgress(entry(updatedAt = 200, number = 10.0), known) shouldBe false
        // Same payload: nothing to push.
        VerseSyncLogic.shouldRestampForFurthestProgress(known.copy(updatedAt = 100), known) shouldBe false
        // Tombstone known: a server delete is never resurrected by progress.
        VerseSyncLogic.shouldRestampForFurthestProgress(
            entry(updatedAt = 200, number = 20.0),
            entry(updatedAt = 200, number = 15.0, deleted = true),
        ) shouldBe false
        // Local tombstone (unfavorite) never re-stamps as a favorite.
        VerseSyncLogic.shouldRestampForFurthestProgress(
            entry(updatedAt = 200, number = 20.0, deleted = true),
            known,
        ) shouldBe false
        // Local stamp already newer: the normal push path handles it.
        VerseSyncLogic.shouldRestampForFurthestProgress(entry(updatedAt = 300, number = 20.0), known) shouldBe false
        // Older local stamp with progress ahead (heal condition): the
        // same divergence shape as the tie, re-stamped the same way.
        VerseSyncLogic.shouldRestampForFurthestProgress(entry(updatedAt = 100, number = 20.0), known) shouldBe true
    }

    @Test
    fun `heal never resurrects a pending local unfavorite`() {
        // Critic G1 (Wave 0b fix4): the snapshot holds the entry @S
        // (server stamp); the device clock runs 2 minutes slow
        // (inside the tolerated 5-minute skew), so the unfavorite's
        // trigger stamp is S-120s — real-time newest, stamp-wise
        // older than the snapshot. No new server write exists. The
        // pre-fix heal condition (payload differs at an
        // equal-or-older stamp) fired on exactly this shape and
        // re-favorited the entry before the tombstone push could
        // fire; pin that mechanism, then assert the guard blocks it.
        val s = 1_000_000L
        val known = entry(updatedAt = s, number = 12.0)
        val localUnfavorite = entry(updatedAt = s - 120_000, number = 12.0, deleted = true)
        VerseSyncLogic.samePayload(localUnfavorite, known) shouldBe false
        (localUnfavorite.updatedAt <= known.updatedAt) shouldBe true
        VerseSyncLogic.shouldHealApply(localUnfavorite, known) shouldBe false

        // With heal skipped, the entry stays out of the favorites
        // snapshot and the push diff emits a tombstone stamped on
        // the server-corrected clock, which beats the snapshot
        // stamp under strict-newer LWW: the delete converges.
        val tombstones = VerseSyncLogic.diff(
            previous = mapOf(known.key to known),
            current = emptyMap(),
            nowMs = s + 30_000,
        )
        tombstones.size shouldBe 1
        tombstones[0].deleted shouldBe true
        tombstones[0].updatedAt shouldBe s + 30_000
        VerseSyncLogic.incomingWins(tombstones[0].updatedAt, known.updatedAt) shouldBe true

        // Same-second tie variant (unfavorite stamp ties the
        // snapshot stamp at 1s trigger granularity): heal still
        // skips — there is no competing server write for the
        // server-wins tie-break to favor — and the tombstone's
        // corrected stamp orders the delete. Pull-apply tie
        // semantics are unchanged: a competing server write tied
        // with the unfavorite still applies.
        val tiedUnfavorite = entry(updatedAt = s, number = 12.0, deleted = true)
        VerseSyncLogic.shouldHealApply(tiedUnfavorite, known) shouldBe false
        VerseSyncLogic.shouldApplyServerEntry(
            entry(updatedAt = s, number = 13.0),
            tiedUnfavorite,
            known,
        ) shouldBe true
    }

    @Test
    fun `heal still repairs genuine snapshot divergence`() {
        val known = entry(updatedAt = 200, number = 20.0)
        // Content divergence at an equal stamp (the blocked-tie
        // shape heal exists for): the snapshot copy applies.
        VerseSyncLogic.shouldHealApply(entry(updatedAt = 200, number = 15.0), known) shouldBe true
        // Content divergence at an older local stamp: still heals.
        VerseSyncLogic.shouldHealApply(entry(updatedAt = 100, number = 15.0), known) shouldBe true
        // Symmetric case: a snapshot tombstone over a stale local
        // favorite heals to deleted — the server delete wins over
        // the older local favorite (correct LWW).
        VerseSyncLogic.shouldHealApply(
            entry(updatedAt = 100, number = 15.0),
            entry(updatedAt = 200, number = 15.0, deleted = true),
        ) shouldBe true
        // A local favorite stamped newer than the tombstone is a
        // genuine newer edit: no heal, the push path carries it.
        VerseSyncLogic.shouldHealApply(
            entry(updatedAt = 300, number = 15.0),
            entry(updatedAt = 200, number = 15.0, deleted = true),
        ) shouldBe false
        // Same payload: nothing to repair, whatever the stamps.
        VerseSyncLogic.shouldHealApply(entry(updatedAt = 100, number = 20.0), known) shouldBe false
        // Local stamp newer than the snapshot: the normal push path
        // handles the edit, heal stays out.
        VerseSyncLogic.shouldHealApply(entry(updatedAt = 300, number = 15.0), known) shouldBe false
        // Both sides deleted: the unfavorite guard does not apply
        // (the snapshot is not live), so a payload divergence at an
        // equal-or-older stamp still heals to the snapshot copy.
        VerseSyncLogic.shouldHealApply(
            entry(updatedAt = 200, number = 15.0, deleted = true),
            entry(updatedAt = 200, number = 20.0, deleted = true),
        ) shouldBe true
    }

    @Test
    fun `re-favorite merges furthest progress past a tombstone`() {
        // Critic H1 (Wave 0b fix5): device B read to 20, synced,
        // unfavorited — tombstone(progress 20)@2000. This device
        // (progress 15) pulled it: unfavorited, but the tombstone
        // apply never lands progress 20 locally. The user
        // re-favorites @4000 with no new reading. The raw local
        // entry trails the tombstone's progress, so the push
        // loop's progress guard blocked the re-favorite on every
        // sync forever; pin that mechanism, then assert the
        // merged push carries the furthest progress instead.
        val tombstone = entry(updatedAt = 2000, number = 20.0, position = 7.0, deleted = true)
        val refavorite = entry(updatedAt = 4000, number = 15.0, position = 3.0)
        (refavorite.progress.number < tombstone.progress.number) shouldBe true

        val merged = VerseSyncLogic.mergedForPush(refavorite, tombstone)
        merged?.deleted shouldBe false
        merged?.progress?.number shouldBe 20.0
        // Position comes from the side supplying the max number.
        merged?.progress?.position shouldBe 7.0
        merged?.status shouldBe SyncLibraryEntry.STATUS_READING
        // The merged stamp beats the tombstone under strict-newer,
        // and the merge regresses nothing the guards protect.
        merged?.updatedAt shouldBe 4000
        VerseSyncLogic.incomingWins(merged?.updatedAt ?: 0, tombstone.updatedAt) shouldBe true
        ((merged?.progress?.number ?: 0.0) < tombstone.progress.number) shouldBe false

        // Convergence: after the merged push applies, the snapshot
        // holds the merged entry. The next pull/heal lands its
        // progress in the local DB — pull-apply wins the stamp
        // tie against the trailing local payload, and heal fires
        // on the same shape (both live, local stamp not newer).
        val applied = merged ?: error("merged push expected")
        VerseSyncLogic.shouldApplyServerEntry(applied, refavorite, applied) shouldBe true
        VerseSyncLogic.shouldHealApply(refavorite, applied) shouldBe true

        // Once progress 20 lands, the local payload equals the
        // snapshot: no heal, no re-merge, no push — second cycle
        // is a no-op (no loop).
        val landed = entry(updatedAt = 4000, number = 20.0, position = 7.0)
        VerseSyncLogic.samePayload(landed, applied) shouldBe true
        VerseSyncLogic.shouldHealApply(landed, applied) shouldBe false
        VerseSyncLogic.mergedForPush(landed, applied) shouldBe null
    }

    @Test
    fun `re-favorite carries completion from a completed tombstone`() {
        // Critic H1b: the tombstone is completed@30; this device
        // read all 30 but its source status is not COMPLETED, so
        // the local status is reading and the completion guard
        // blocked the re-favorite at equal progress. The merge
        // carries completed from either side.
        val tombstone = entry(
            updatedAt = 2000,
            number = 30.0,
            position = 9.0,
            status = SyncLibraryEntry.STATUS_COMPLETED,
            deleted = true,
        )
        val refavorite = entry(updatedAt = 4000, number = 30.0, position = 4.0)
        val completionGuardBlocks = tombstone.status == SyncLibraryEntry.STATUS_COMPLETED &&
            refavorite.status != SyncLibraryEntry.STATUS_COMPLETED &&
            refavorite.progress.number <= tombstone.progress.number
        completionGuardBlocks shouldBe true

        val merged = VerseSyncLogic.mergedForPush(refavorite, tombstone)
        merged?.status shouldBe SyncLibraryEntry.STATUS_COMPLETED
        merged?.progress?.number shouldBe 30.0
        // Number tie: the greater position (furthest within the
        // same chapter) wins.
        merged?.progress?.position shouldBe 9.0
        merged?.deleted shouldBe false
        VerseSyncLogic.incomingWins(merged?.updatedAt ?: 0, tombstone.updatedAt) shouldBe true

        // A locally completed re-favorite keeps completed against
        // an uncompleted tombstone, with its own position (its
        // number is the max).
        val localCompleted = VerseSyncLogic.mergedForPush(
            entry(
                updatedAt = 4000,
                number = 30.0,
                position = 4.0,
                status = SyncLibraryEntry.STATUS_COMPLETED,
            ),
            entry(updatedAt = 2000, number = 20.0, position = 7.0, deleted = true),
        )
        localCompleted?.status shouldBe SyncLibraryEntry.STATUS_COMPLETED
        localCompleted?.progress?.number shouldBe 30.0
        localCompleted?.progress?.position shouldBe 4.0
    }

    @Test
    fun `re-favorite ahead of tombstone progress is unchanged`() {
        // Critic SYM2 regression: the local favorite already leads
        // the tombstone's progress, so the merge is the local
        // entry itself — same payload and stamp the normal push
        // path produced before the merge existed.
        val tombstone = entry(updatedAt = 2000, number = 12.0, position = 7.0, deleted = true)
        val refavorite = entry(updatedAt = 5000, number = 20.0, position = 3.0)
        val merged = VerseSyncLogic.mergedForPush(refavorite, tombstone)
        merged?.progress?.number shouldBe 20.0
        merged?.progress?.position shouldBe 3.0
        merged?.status shouldBe SyncLibraryEntry.STATUS_READING
        merged?.updatedAt shouldBe VerseSyncLogic.nextUpdatedAt(tombstone.updatedAt, refavorite.updatedAt)
        VerseSyncLogic.samePayload(merged ?: error("merged push expected"), refavorite) shouldBe true

        // A missing local anilistId is filled from the tombstone;
        // a present local one wins.
        VerseSyncLogic.mergedForPush(refavorite.copy(anilistId = null), tombstone)?.anilistId shouldBe 105398
        VerseSyncLogic.mergedForPush(
            refavorite.copy(anilistId = 42),
            tombstone.copy(anilistId = 7),
        )?.anilistId shouldBe 42
    }

    @Test
    fun `re-favorite merge guards`() {
        val tombstone = entry(updatedAt = 2000, number = 20.0, deleted = true)
        // Live-vs-live never merges: the progress guard still owns
        // a trailing local entry (F1 path unchanged).
        VerseSyncLogic.mergedForPush(
            entry(updatedAt = 4000, number = 15.0),
            entry(updatedAt = 2000, number = 20.0),
        ) shouldBe null
        // A local tombstone never merges into a live push — this
        // is the browsed/unfavorited shape localEntryFor builds
        // (deleted = !favorite), against a live or a deleted
        // known entry alike.
        VerseSyncLogic.mergedForPush(
            entry(updatedAt = 4000, number = 15.0, deleted = true),
            tombstone,
        ) shouldBe null
        VerseSyncLogic.mergedForPush(
            entry(updatedAt = 4000, number = 15.0, deleted = true),
            entry(updatedAt = 2000, number = 20.0),
        ) shouldBe null
        // Stamp not strictly newer than the tombstone: the
        // tombstone is the LWW winner and heal applies it; the
        // merge must not resurrect the entry.
        VerseSyncLogic.mergedForPush(entry(updatedAt = 2000, number = 15.0), tombstone) shouldBe null
        VerseSyncLogic.mergedForPush(entry(updatedAt = 1000, number = 25.0), tombstone) shouldBe null
        VerseSyncLogic.shouldHealApply(entry(updatedAt = 1000, number = 25.0), tombstone) shouldBe true
    }

    @Test
    fun `merge applies LWW per entry key`() {
        val stored = mapOf(entry().key to entry(updatedAt = 100))
        val merged = VerseSyncLogic.merge(
            stored,
            listOf(
                entry(updatedAt = 90, number = 5.0),
                entry(url = "/other", updatedAt = 10),
            ),
        )
        merged[entry().key]?.progress?.number shouldBe 12.0
        merged["1|/other"]?.updatedAt shouldBe 10

        val mergedNewer = VerseSyncLogic.merge(stored, listOf(entry(updatedAt = 200, number = 20.0)))
        mergedNewer[entry().key]?.progress?.number shouldBe 20.0
    }

    @Test
    fun `next updatedAt never moves backwards`() {
        VerseSyncLogic.nextUpdatedAt(null, 50) shouldBe 50
        VerseSyncLogic.nextUpdatedAt(100, 50) shouldBe 101
        VerseSyncLogic.nextUpdatedAt(100, 150) shouldBe 150
    }

    @Test
    fun `diff emits changes and tombstones only`() {
        val previous = mapOf(
            entry().key to entry(updatedAt = 100),
            entry(url = "/gone").key to entry(url = "/gone", updatedAt = 80),
        )
        val current = mapOf(
            entry().key to entry(updatedAt = 100),
            entry(url = "/new").key to entry(url = "/new", updatedAt = 0),
        )
        val changed = VerseSyncLogic.diff(previous, current, nowMs = 500)
        changed.size shouldBe 2
        changed.first { it.url == "/new" }.updatedAt shouldBe 500
        val tombstone = changed.first { it.url == "/gone" }
        tombstone.deleted shouldBe true
        tombstone.updatedAt shouldBe 500
    }

    @Test
    fun `diff ignores timestamp-only differences`() {
        val previous = mapOf(entry().key to entry(updatedAt = 100))
        val current = mapOf(entry().key to entry(updatedAt = 999))
        VerseSyncLogic.diff(previous, current, nowMs = 1000) shouldBe emptyList()
    }

    @Test
    fun `push chunking respects backend batch limit`() {
        val entries = (1..1001).map { entry(url = "/$it") }
        val chunks = VerseSyncLogic.chunkForPush(entries)
        chunks.map { it.size } shouldBe listOf(500, 500, 1)
    }

    @Test
    fun `appliedOnly keeps only server-applied entries for the snapshot`() {
        val pushed = listOf(
            entry(url = "/a", updatedAt = 200),
            entry(url = "/b", updatedAt = 200),
            entry(url = "/c", updatedAt = 200),
        )
        val applied = VerseSyncLogic.appliedOnly(pushed, setOf("1|/a", "1|/c"))
        applied.map { it.url } shouldBe listOf("/a", "/c")
        VerseSyncLogic.appliedOnly(pushed, emptySet()) shouldBe emptyList()
    }

    @Test
    fun `skipped entries stay dirty instead of merging as synced`() {
        val known = mapOf(entry().key to entry(updatedAt = 100, number = 12.0))
        val pushed = listOf(entry(updatedAt = 200, number = 20.0))
        // Server skipped the push (kept a newer row): snapshot must keep
        // the pre-push known state so the next diff still sees the edit.
        val merged = VerseSyncLogic.merge(known, VerseSyncLogic.appliedOnly(pushed, emptySet()))
        merged[entry().key]?.progress?.number shouldBe 12.0
        merged[entry().key]?.updatedAt shouldBe 100
    }

    @Test
    fun `applied entries merge at their effective clamped stamps`() {
        // Critic P-N: device clock 1h fast pushes stamp F=S+1h; the
        // server clamps to S and reports it in appliedStamps.
        val serverTime = 1_000_000L
        val pushed = listOf(entry(updatedAt = serverTime + 3_600_000, number = 20.0))
        val applied = VerseSyncLogic.appliedWithEffectiveStamps(
            pushed = pushed,
            appliedKeys = setOf(pushed[0].key),
            appliedStamps = mapOf(pushed[0].key to serverTime),
            serverTimeMs = serverTime,
        )
        applied[0].updatedAt shouldBe serverTime
        applied[0].progress.number shouldBe 20.0

        val merged = VerseSyncLogic.mergeApplied(
            mapOf(entry().key to entry(updatedAt = 100, number = 12.0)),
            applied,
        )
        merged[entry().key]?.updatedAt shouldBe serverTime
        // The blindness is gone: another device's edit at S+60s now
        // wins against the snapshot instead of losing to F.
        VerseSyncLogic.incomingWins(serverTime + 60_000, merged[entry().key]?.updatedAt) shouldBe true
    }

    @Test
    fun `effective stamp falls back to the serverTime plus skew cap`() {
        val serverTime = 1_000_000L
        val fastStamp = serverTime + 3_600_000
        // No appliedStamps (older backend): cap at serverTime + skew.
        VerseSyncLogic.effectiveAppliedStamp(fastStamp, null, serverTime) shouldBe
            serverTime + VerseSyncLogic.MAX_CLOCK_SKEW_MS
        // Within-skew stamps pass through unchanged.
        VerseSyncLogic.effectiveAppliedStamp(serverTime + 60_000, null, serverTime) shouldBe
            serverTime + 60_000
        // A reported applied stamp always wins over the fallback cap.
        VerseSyncLogic.effectiveAppliedStamp(fastStamp, serverTime, serverTime) shouldBe serverTime
        // Missing serverTime: no cap available, stamp unchanged.
        VerseSyncLogic.effectiveAppliedStamp(fastStamp, null, 0) shouldBe fastStamp

        // mergeApplied replaces outright: a clamped stamp tying the
        // snapshot still lands (the server already stored it).
        val known = mapOf(entry().key to entry(updatedAt = serverTime, number = 12.0))
        val applied = listOf(entry(updatedAt = serverTime, number = 20.0))
        VerseSyncLogic.mergeApplied(known, applied)[entry().key]?.progress?.number shouldBe 20.0
    }

    @Test
    fun `seq paging adopts a server cursor reset`() {
        // Normal advance: keep paging from the returned cursor.
        VerseSyncLogic.seqPageDecision(10, 25, 1000) shouldBe
            VerseSyncLogic.SeqPageDecision(cursor = 25, continuePaging = true)
        // Empty page: caught up, cursor unchanged.
        VerseSyncLogic.seqPageDecision(25, 25, 0) shouldBe
            VerseSyncLogic.SeqPageDecision(cursor = 25, continuePaging = false)
        // Reset with entries (critic P-A): adopt the sane cursor and
        // keep paging from it.
        VerseSyncLogic.seqPageDecision(999_999_999, 2, 2) shouldBe
            VerseSyncLogic.SeqPageDecision(cursor = 2, continuePaging = true)
        // Reset with an empty page: adopt the returned counter, stop.
        VerseSyncLogic.seqPageDecision(999_999_999, 5, 0) shouldBe
            VerseSyncLogic.SeqPageDecision(cursor = 5, continuePaging = false)
        // No advance with entries: stop defensively instead of looping.
        VerseSyncLogic.seqPageDecision(25, 25, 10) shouldBe
            VerseSyncLogic.SeqPageDecision(cursor = 25, continuePaging = false)
    }

    @Test
    fun `server time offset corrects a fast device clock`() {
        // Device clock 4 minutes fast: serverTime trails local now.
        val offset = VerseSyncLogic.serverTimeOffsetMs(serverTimeMs = 1_000_000, localNowMs = 1_240_000)
        offset shouldBe -240_000L
        VerseSyncLogic.correctedNowMs(localNowMs = 1_240_000, offsetMs = offset) shouldBe 1_000_000L
        // Missing serverTime (older backend) means no correction.
        VerseSyncLogic.serverTimeOffsetMs(serverTimeMs = 0, localNowMs = 1_240_000) shouldBe 0L
    }

    @Test
    fun `backoff grows and caps`() {
        VerseSyncLogic.backoffMs(0) shouldBe 30_000L
        VerseSyncLogic.backoffMs(1) shouldBe 120_000L
        VerseSyncLogic.backoffMs(2) shouldBe 600_000L
        VerseSyncLogic.backoffMs(9) shouldBe 1_800_000L
    }

    @Test
    fun `refresh decision uses skew window`() {
        VerseAuthLogic.shouldRefresh(expiresAtMs = 1_000_000, nowMs = 0) shouldBe false
        VerseAuthLogic.shouldRefresh(expiresAtMs = 60_000, nowMs = 0) shouldBe true
        VerseAuthLogic.shouldRefresh(expiresAtMs = 59_999, nowMs = 0) shouldBe true
    }

    @Test
    fun `only first 401 retries after refresh`() {
        VerseAuthLogic.shouldRetryAfterRefresh(401, alreadyRetried = false) shouldBe true
        VerseAuthLogic.shouldRetryAfterRefresh(401, alreadyRetried = true) shouldBe false
        VerseAuthLogic.shouldRetryAfterRefresh(500, alreadyRetried = false) shouldBe false
    }

    @Test
    fun `work key prefers anilist id`() {
        VerseWorkKey.forWork(105398, "Solo Leveling", "manga") shouldBe "anilist:105398"
    }

    @Test
    fun `work key title normalization mirrors backend`() {
        VerseWorkKey.forWork(null, "  Solo   Leveling!! ", "manga") shouldBe "title:solo leveling|manga"
        VerseWorkKey.forWork(null, "Pokémon", "anime") shouldBe "title:pokemon|anime"
        VerseWorkKey.forWork(0, "One Piece", "anime") shouldBe "title:one piece|anime"
    }
}
