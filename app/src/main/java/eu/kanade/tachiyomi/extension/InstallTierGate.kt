package eu.kanade.tachiyomi.extension

/**
 * Last-moment content-tier gate for bulk extension installs.
 *
 * A bulk run registers one gate per package before its download
 * starts; the installers consult it immediately before the
 * package-install step — after the download, before anything
 * lands — so lowering the content setting while a download is
 * in flight aborts that install instead of landing a source
 * the lowered tier then hides. Packages with no registered
 * gate (manual single installs, updates tapped by the user)
 * are always permitted: an explicit tap stays the user's own
 * choice.
 *
 * A gate's lifetime is tied to the installer entry, not to the
 * bulk run's collector. The installer marks the entry started
 * at dispatch ([onInstallerEntryStarted]) and settled when the
 * entry reaches a terminal step ([onInstallerEntrySettled]).
 * The collector's release ([unregister]) is deferred while an
 * entry is active, so no cancel path — management Cancel,
 * download-all Stop, a collector timeout — can detach the
 * gate from an install that is still running: the installer's
 * own pre-commit check keeps seeing the gate until the entry
 * itself settles.
 *
 * Belt: an entry that never settles (result broadcast lost
 * while its service stays alive, a LEGACY prompt never
 * answered, process death between dispatch and settle) must
 * not leak its gate forever. The expiry clock starts at
 * activation, not dispatch: a service entry activates when
 * the installer's queue check arms its watchdog
 * ([onInstallerEntryActivated]), and a LEGACY entry activates
 * when its prompt launches. An entry still active past
 * [INSTALL_TIMEOUT_MS] plus [GATE_EXPIRY_BUFFER_MS] from
 * activation has no settle left to come — the watchdog
 * settles service entries at [INSTALL_TIMEOUT_MS] — so the
 * gate expires it (see [expireStaleEntryLocked]). A queued
 * entry (dispatched, never activated: waiting behind another
 * install, or waiting for Shizuku permission) never expires:
 * its gate survives until it activates, settles, or its
 * service is destroyed (which settles queued entries), so a
 * long queue wait can never let an entry activate ungated.
 * Expiry cannot reopen the tier hole for service entries:
 * the watchdog abandons the PackageInstaller session or
 * flags the Shizuku entry cancelled before expiry can fire,
 * so no wedged entry can still commit afterwards.
 *
 * Clock: every stamp, expiry, and witness deadline here runs
 * on [monotonicNowMs], the same monotonic basis the
 * installers' `delay()` watchdogs run on. A wall clock
 * would count device suspend (and NTP/user jumps) that the
 * watchdog does not: after a suspend mid-install the gate
 * could expire while the watchdog still had minutes left,
 * detaching the gate from an entry that can still commit.
 * On one basis the watchdog always settles first.
 */
object InstallTierGate {

    /**
     * One install may take at most this long before it counts
     * as failed: the collectors' timeout and the installer
     * services' watchdog bound, shared so the two can never
     * drift apart.
     */
    const val INSTALL_TIMEOUT_MS = 10 * 60 * 1000L

    /**
     * How long a claim-time baseline await may take before
     * it counts as failed: the read is one package-manager
     * lookup plus one archive parse, so this only ever
     * fires on a wedged read. Shared by the claim baseline
     * in the download-all manager and the installer
     * services' entry baselines, so every baseline await —
     * owner dispatch, settle witness, watchdog — settles
     * within the same bound instead of wedging on a read
     * that hangs instead of throwing.
     */
    const val BASELINE_TIMEOUT_MS = 60 * 1000L

    /**
     * Grace past [INSTALL_TIMEOUT_MS] before a still-active
     * entry is expired as gone: covers the watchdog's own
     * settle after it fires at [INSTALL_TIMEOUT_MS].
     */
    private const val GATE_EXPIRY_BUFFER_MS = 2 * 60 * 1000L

    /**
     * Monotonic milliseconds for all gate timing: derived
     * from [System.nanoTime], matching the clock `delay()`
     * schedules on, so gate expiry and the installer
     * watchdogs can never diverge across device suspend or
     * wall-clock changes. Values are only ever compared
     * against other [monotonicNowMs] readings (stamps and
     * deadlines from this object); never mix in wall-clock
     * readings.
     */
    fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000

    private val lock = Any()
    private val gates = mutableMapOf<String, GateState>()

    /**
     * The judging gate captured by a manual dispatch: a
     * single explicit tap is the user's own choice and is
     * never re-judged by a bulk run's tier gate. A dispatch
     * captures this when the package's only gate state is a
     * released bulk collector's (see
     * [onInstallerEntryStarted]): the bulk collector
     * dispatches while it still owns the gate, so a dispatch
     * arriving after its release can only be a manual one —
     * claim exclusivity keeps a manual dispatch from ever
     * racing a live bulk install of the same package.
     */
    private val manualGate: () -> Boolean = { true }

    private class GateState(var gate: () -> Boolean) {
        var collectorReleased = false

        /**
         * Installer entries not yet settled, by download id.
         * Keyed by entry identity so one entry's settle or
         * expiry can never detach another entry's gate.
         */
        val entries = mutableMapOf<Long, EntryRecord>()
    }

    private class EntryRecord(
        /**
         * True for service entries (PackageInstaller, Shizuku):
         * the installer's watchdog bounds them, so witness
         * settles wait for their watchdog deadline. LEGACY and
         * PRIVATE entries settle on a user tap or synchronously
         * and keep a bounded witness wait instead.
         */
        val watchdogBounded: Boolean,

        /**
         * The gate lambda — the extension metadata it
         * captured — in force at this entry's dispatch. A
         * later [register] for the same package (a second
         * run re-registering while this entry is still
         * queued) replaces [GateState.gate] for future
         * dispatches only; this entry is judged by its own
         * captured metadata for its whole life, so a
         * re-fetched index entry with different warning
         * metadata can never re-judge an install already
         * dispatched under the old metadata (or credit its
         * tier-block to the wrong run).
         */
        val gate: () -> Boolean,
    ) {
        /** When the entry activated, for the expiry belt; null while queued. */
        var activatedAtMs: Long? = null
    }

    fun register(pkgName: String, gate: () -> Boolean) {
        synchronized(lock) {
            val existing = gates[pkgName]
            if (existing == null) {
                gates[pkgName] = GateState(gate)
            } else {
                expireStaleEntryLocked(pkgName, existing)
                if (gates[pkgName] === existing) {
                    // A wedged earlier entry may still be active;
                    // keep its entry records so its late settle can
                    // never detach this registration. Replacing
                    // the gate re-judges future dispatches only:
                    // each live entry keeps the metadata it
                    // captured at its own dispatch.
                    existing.gate = gate
                    existing.collectorReleased = false
                } else {
                    // Expiry removed the stale state: register
                    // fresh instead of writing into an orphan.
                    gates[pkgName] = GateState(gate)
                }
            }
        }
    }

    /**
     * Collector-side release. Removes [gate] only if it is
     * still the registered one and no installer entry is
     * active for the package; while an entry is active the
     * release is recorded and the entry's settle removes the
     * gate instead.
     */
    fun unregister(pkgName: String, gate: () -> Boolean) {
        synchronized(lock) {
            val state = gates[pkgName] ?: return
            if (state.gate !== gate) return
            state.collectorReleased = true
            expireStaleEntryLocked(pkgName, state)
            removeIfSettled(pkgName, state)
        }
    }

    /**
     * Marks an installer entry as started for [pkgName].
     * Called once per install dispatch (service, LEGACY, or
     * PRIVATE); a package with no registered gate is a manual
     * install and is ignored. Dispatch alone never starts the
     * expiry clock: a queued entry keeps its gate until it
     * activates, settles, or its service is destroyed.
     *
     * The record captures the gate that judges this entry
     * for its whole life. A bulk dispatch arrives while its
     * collector still owns the gate and captures the bulk
     * gate. A dispatch arriving after the collector released
     * — the bulk owner settled by timeout while its entry
     * stayed queued, and the user retries the package by
     * hand — is a manual dispatch: it captures [manualGate]
     * and is judged as the user's explicit choice, never by
     * the dead run's gate. Entries the released collector
     * already dispatched keep their captured bulk gate, so
     * bulk gating is not weakened.
     */
    fun onInstallerEntryStarted(pkgName: String?, downloadId: Long, watchdogBounded: Boolean) {
        if (pkgName == null) return
        synchronized(lock) {
            gates[pkgName]?.let { state ->
                expireStaleEntryLocked(pkgName, state)
                // Expiry may have removed the state (its
                // collector already released): this dispatch
                // then has no gate to attach to.
                if (gates[pkgName] !== state) return@let
                // Capture the registration in force at
                // dispatch: the entry keeps this metadata
                // even if a later register replaces the
                // package's gate while it is queued. A
                // released collector's gate is no longer in
                // force for new dispatches: this dispatch is
                // manual and captures the permissive record.
                val judgingGate = if (state.collectorReleased) manualGate else state.gate
                state.entries[downloadId] = EntryRecord(watchdogBounded, judgingGate)
            }
        }
    }

    /**
     * Marks the entry [downloadId] for [pkgName] as activated:
     * the expiry clock starts here. Service entries activate
     * when the installer's queue check arms their watchdog;
     * LEGACY entries activate when the system prompt launches.
     * Idempotent — a repeated activation never restarts the
     * clock.
     */
    fun onInstallerEntryActivated(pkgName: String?, downloadId: Long) {
        if (pkgName == null) return
        synchronized(lock) {
            val record = gates[pkgName]?.entries?.get(downloadId) ?: return
            if (record.activatedAtMs == null) {
                record.activatedAtMs = monotonicNowMs()
            }
        }
    }

    /**
     * Marks the entry [downloadId] for [pkgName] as settled.
     * The gate is removed once the last active entry settles
     * and the collector has released it.
     */
    fun onInstallerEntrySettled(pkgName: String?, downloadId: Long) {
        if (pkgName == null) return
        synchronized(lock) {
            val state = gates[pkgName] ?: return
            state.entries.remove(downloadId)
            removeIfSettled(pkgName, state)
        }
    }

    /**
     * Settles one entry for [pkgName] when the caller cannot
     * name it (a dead service start or activity start whose
     * download id never arrived). Settling by download id
     * ([onInstallerEntrySettled] with an id, reached through
     * the install flow's terminal step) is the only precise
     * path; every dead-start caller that still has its id
     * settles there. This fallback exists only for a start
     * whose id never arrived, and it prefers the activated
     * record: a LEGACY entry activates at prompt launch,
     * before its activity starts, so a dead activity start
     * owns an activated record — while an unactivated record
     * is a queued entry still waiting in a live service,
     * whose gate must not be detached from under it. With
     * no activated record, the latest record is the most
     * recent dispatch — the dead one (a live queued entry
     * was dispatched earlier, and a destroyed service
     * settles its queue by id before this can steal it).
     */
    fun onInstallerEntrySettled(pkgName: String?) {
        if (pkgName == null) return
        synchronized(lock) {
            val state = gates[pkgName] ?: return
            val deadKey = state.entries.entries
                .lastOrNull { it.value.activatedAtMs != null }?.key
                ?: state.entries.keys.lastOrNull()
                ?: return
            state.entries.remove(deadKey)
            removeIfSettled(pkgName, state)
        }
    }

    /**
     * Whether an installer entry for [pkgName] is still
     * active under a registered gate, queued entries
     * included. Stop settles poll this to run their landed
     * witness only after the entry settles.
     */
    fun hasActiveEntry(pkgName: String): Boolean {
        return synchronized(lock) { gates[pkgName]?.entries?.isNotEmpty() == true }
    }

    /**
     * The watchdog deadline of the earliest activated service
     * entry for [pkgName] — activation plus
     * [INSTALL_TIMEOUT_MS] plus [GATE_EXPIRY_BUFFER_MS], on
     * the [monotonicNowMs] basis — or null when no service
     * entry has activated yet. Stop settles wait until the
     * entry settles or this deadline passes, whichever comes
     * first: witnessing earlier would count a package that
     * lands at its watchdog settle as not installed. Callers
     * must compare against [monotonicNowMs], never a wall
     * clock.
     */
    fun entryWitnessDeadlineMs(pkgName: String): Long? {
        return synchronized(lock) {
            val state = gates[pkgName] ?: return@synchronized null
            // Expire first: a stale activated entry past its
            // belt must not contribute a deadline already in
            // the past (or mask a live queued entry's cap) —
            // the deadline describes entries that can still
            // settle, and an expired entry is gone.
            expireStaleEntryLocked(pkgName, state)
            if (gates[pkgName] !== state) return@synchronized null
            state.entries.values
                .filter { it.watchdogBounded }
                .mapNotNull { it.activatedAtMs }
                .minOrNull()
                ?.plus(INSTALL_TIMEOUT_MS + GATE_EXPIRY_BUFFER_MS)
        }
    }

    /**
     * Whether a service entry (watchdog-bounded, activated or
     * still queued) exists for [pkgName]. A queued service
     * entry has no deadline yet but will activate and settle
     * through its watchdog chain, so witness settles keep
     * waiting for it instead of applying the LEGACY bound.
     */
    fun hasWatchdogEntry(pkgName: String): Boolean {
        return synchronized(lock) {
            gates[pkgName]?.entries?.values?.any { it.watchdogBounded } == true
        }
    }

    /**
     * Expires activated entries still marked active past
     * [INSTALL_TIMEOUT_MS] plus [GATE_EXPIRY_BUFFER_MS] from
     * activation: the service watchdog settles service
     * entries at [INSTALL_TIMEOUT_MS] and a destroyed service
     * settles its entries in onDestroy, so past the buffer
     * the owning entry is gone and no settle will ever arrive
     * (LEGACY prompt never answered, process death between
     * dispatch and settle). Queued entries never expire: they
     * have not activated, their watchdog has not armed, and
     * expiring them would let them activate ungated. Without
     * this belt the gate would leak forever and silently
     * settle every later manual install of the package below
     * its tier. Caller must hold [lock].
     */
    private fun expireStaleEntryLocked(pkgName: String, state: GateState) {
        val nowMs = monotonicNowMs()
        val expiredKeys = state.entries.entries
            .filter { (_, record) ->
                val activatedAtMs = record.activatedAtMs ?: return@filter false
                nowMs - activatedAtMs > INSTALL_TIMEOUT_MS + GATE_EXPIRY_BUFFER_MS
            }
            .map { it.key }
        if (expiredKeys.isEmpty()) return
        expiredKeys.forEach { state.entries.remove(it) }
        removeIfSettled(pkgName, state)
    }

    private fun removeIfSettled(pkgName: String, state: GateState) {
        if (state.entries.isEmpty() && state.collectorReleased) {
            gates.remove(pkgName)
        }
    }

    /**
     * Non-entry [isPermitted], for a caller that cannot
     * name its entry (a dead activity start whose download
     * id never arrived). One rule with the entry-aware
     * overload: while the bulk collector owns the gate the
     * live bulk gate judges; once the collector released,
     * the gate in force for new dispatches is [manualGate]
     * — a released bulk gate must never judge a manual
     * dispatch that arrived after its run settled, and a
     * dead start after release is that manual dispatch.
     * Under a live bulk gate the bulk gate still judges
     * here, and the entry's own activation is judged again
     * entry-aware, so no dispatch slips past either way.
     */
    fun isPermitted(pkgName: String?): Boolean {
        // Fail closed: every install resolves its package
        // before dispatch, so a null package here means the
        // install could not be identified — it must never be
        // silently permitted past a bulk gate.
        if (pkgName == null) return false
        val gate = synchronized(lock) {
            gates[pkgName]?.let { expireStaleEntryLocked(pkgName, it) }
            val state = gates[pkgName] ?: return@synchronized null
            if (state.collectorReleased) manualGate else state.gate
        } ?: return true
        return gate()
    }

    /**
     * Entry-aware [isPermitted]: the entry [downloadId] for
     * [pkgName] is judged by the gate metadata it captured
     * at dispatch ([EntryRecord.gate]), never by a later
     * registration's lambda. An unknown entry falls back to
     * the gate in force for new dispatches: the live bulk
     * gate while its collector owns it, or [manualGate]
     * once the collector released — a released bulk gate
     * must never judge a manual dispatch that arrived after
     * its run settled.
     */
    fun isPermitted(pkgName: String?, downloadId: Long): Boolean {
        if (pkgName == null) return false
        val gate = synchronized(lock) {
            gates[pkgName]?.let { expireStaleEntryLocked(pkgName, it) }
            val state = gates[pkgName] ?: return@synchronized null
            state.entries[downloadId]?.gate
                ?: if (state.collectorReleased) manualGate else state.gate
        } ?: return true
        return gate()
    }
}
