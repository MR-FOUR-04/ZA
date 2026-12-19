package tachiyomi.macrobenchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test

/**
 * Generates the baseline profile by walking Verse's critical user journey.
 *
 * The shipped shell is a labeled four-tab bottom bar —
 * Home | Discover | Library | Profile (see `HomeScreen`) — with Updates,
 * History, Downloads, Sources, and Settings reached as pushed screens
 * from the Profile tab. This journey follows that shell; it must be
 * updated whenever the bottom-bar labels or the Profile destinations
 * change, or the profile silently stops covering startup.
 *
 * Text matching assumes an English (en-US) device locale, matching the
 * AOSP emulator setup in `macrobenchmark/README.md`.
 *
 * The journey fails loudly: every tab switch is verified against a
 * screen-unique marker, a derailed cover click must recover through
 * Back, and a missing Settings row throws. A generator that tolerates
 * a derailed journey produces a confident, wrong profile — worse
 * than none — so the only tolerated absences are the genuinely
 * optional surfaces (first-run screens on a set-up install, and
 * network-loaded covers on an offline device), each gated on the
 * surface actually being present.
 */
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() = baselineProfileRule.collect(
        packageName = "com.asgardverse.benchmark",
        profileBlock = {
            fun waitForText(text: String, timeoutMs: Long = 10_000): UiObject2? =
                device.wait(Until.findObject(By.text(text)), timeoutMs)

            fun findText(text: String): UiObject2? = device.findObject(By.text(text))

            /** True when any of [texts] is on screen within [timeoutMs]. */
            fun waitForAnyText(texts: List<String>, timeoutMs: Long = 10_000): Boolean {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (true) {
                    if (texts.any { findText(it) != null }) return true
                    if (System.currentTimeMillis() >= deadline) return false
                    device.waitForIdle(250)
                }
            }

            /**
             * True when [text] appears in the top region of the
             * screen — a screen title, as opposed to the same
             * word repeated as a bottom-bar label.
             */
            fun hasTopTitle(text: String): Boolean = try {
                device.findObjects(By.text(text)).any { title ->
                    title.visibleBounds.top < device.displayHeight / 4
                }
            } catch (e: StaleObjectException) {
                false
            }

            /** True when a bottom-bar tab label sits in the bottom region. */
            fun bottomBarVisible(): Boolean = try {
                listOf("Home", "Discover", "Library", "Profile").any { label ->
                    device.findObjects(By.text(label)).any { tab ->
                        tab.visibleBounds.top > device.displayHeight * 2 / 3
                    }
                }
            } catch (e: StaleObjectException) {
                false
            }

            fun clickObject(target: UiObject2): Boolean = try {
                target.click()
                device.waitForIdle()
                true
            } catch (e: StaleObjectException) {
                false
            }

            fun clickTextIfPresent(text: String, timeoutMs: Long = 5_000): Boolean {
                val target = waitForText(text, timeoutMs) ?: return false
                return clickObject(target)
            }

            // Bottom-bar labels repeat as screen titles (e.g. "Discover"
            // is both the tab label and the Discover top bar), so click
            // the lowest matching object — the bottom navigation item.
            // Objects are re-found on every attempt: trending rows
            // recompose under the lookup and stale handles throw
            // StaleObjectException from both bounds and click. After
            // clicking, the switch is verified against a screen-unique
            // marker; an unverified switch throws instead of letting
            // the journey continue on the wrong screen.
            fun clickBottomNavTab(label: String, verify: () -> Boolean) {
                var clicked = false
                for (attempt in 1..3) {
                    val tab = try {
                        device.findObjects(By.text(label))
                            .maxByOrNull { it.visibleBounds.top }
                    } catch (e: StaleObjectException) {
                        null
                    }
                    if (tab != null && clickObject(tab)) {
                        clicked = true
                        break
                    }
                    device.waitForIdle(500)
                }
                if (!clicked) {
                    throw AssertionError("Bottom-bar tab '$label' could not be clicked")
                }
                if (!verify()) {
                    throw AssertionError("Tab switch to '$label' could not be verified")
                }
            }

            fun scrollDown() {
                val centerX = device.displayWidth / 2
                device.swipe(
                    centerX,
                    (device.displayHeight * 0.7).toInt(),
                    centerX,
                    (device.displayHeight * 0.3).toInt(),
                    10,
                )
                device.waitForIdle()
            }

            fun scrollUp() {
                val centerX = device.displayWidth / 2
                device.swipe(
                    centerX,
                    (device.displayHeight * 0.3).toInt(),
                    centerX,
                    (device.displayHeight * 0.7).toInt(),
                    10,
                )
                device.waitForIdle()
            }

            pressHome()
            startActivityAndWait()

            // Fresh installs land on the language picker, then a guided
            // tour over Home. Dismiss each only when it is actually
            // present, identified by its own text: an ungated "Continue"
            // click would hit Home's Continue section on a set-up
            // install and derail the journey before it starts.
            if (waitForText("Choose your language", 5_000) != null) {
                if (!clickTextIfPresent("Continue")) {
                    throw AssertionError("Language picker shown but Continue not clickable")
                }
            }
            if (waitForAnyText(
                    listOf("Skip tour", "This is your home. New and popular titles appear here."),
                    5_000,
                )
            ) {
                if (!clickTextIfPresent("Skip tour")) {
                    throw AssertionError("Guided tour shown but Skip tour not clickable")
                }
            }

            // Home: trending/continue rows. Verified by the Home
            // title or a Home-only section/search marker.
            clickBottomNavTab("Home") {
                hasTopTitle("Home") ||
                    waitForAnyText(listOf("Search stories", "Top 10 trending", "Continue"))
            }
            scrollDown()
            scrollUp()

            // Discover: search, genre chips, trending cover grid.
            clickBottomNavTab("Discover") {
                hasTopTitle("Discover") ||
                    waitForAnyText(listOf("Add a source to start reading and watching."))
            }
            scrollDown()
            scrollUp()

            // Best-effort work page: covers load from the network, so on
            // an offline device there may be nothing to open. Click the
            // first large clickable below the top quarter (a cover, not
            // a chip or the search field) and confirm the work page by
            // its primary action before scrolling it: source entry
            // screens show "Add to library"; Discover trending covers
            // open WorkDetails, whose primary action is "Find in your
            // sources" (no library toggle there). A click that lands
            // anywhere else must recover through Back to the bottom
            // bar, or the journey throws.
            fun findCover(): UiObject2? = try {
                device.findObjects(By.clickable(true)).firstOrNull { candidate ->
                    val bounds = candidate.visibleBounds
                    bounds.top > device.displayHeight / 4 && bounds.height() > 100
                }
            } catch (e: StaleObjectException) {
                null
            }
            var coverClicked = false
            for (attempt in 1..2) {
                val cover = findCover() ?: break
                if (clickObject(cover)) {
                    coverClicked = true
                    break
                }
            }
            if (coverClicked) {
                if (waitForAnyText(listOf("Add to library", "Find in your sources"), 5_000)) {
                    scrollDown()
                    scrollUp()
                    device.pressBack()
                    device.waitForIdle()
                    if (!bottomBarVisible()) {
                        throw AssertionError("Back from work page did not restore the bottom bar")
                    }
                } else {
                    // Derailment: the click opened something that is
                    // not a work page. Recover through Back and
                    // require the bottom bar; record the recovery
                    // so a profile built on it is never silent.
                    println(
                        "BaselineProfileGenerator: cover click derailed " +
                            "(no work-page action); recovering via Back",
                    )
                    device.pressBack()
                    device.waitForIdle()
                    if (!bottomBarVisible()) {
                        throw AssertionError(
                            "Cover click derailed and Back did not restore the bottom bar",
                        )
                    }
                    println("BaselineProfileGenerator: derailment recovered, bottom bar restored")
                }
            }

            // Library: the followed-titles grid (empty on a fresh
            // install, which still exercises the tab and its empty
            // state).
            clickBottomNavTab("Library") {
                hasTopTitle("Library") ||
                    waitForAnyText(
                        listOf("Titles you save will live here.", "Search your library"),
                    )
            }
            scrollDown()
            scrollUp()

            // Profile, then Settings — a pushed screen from the Profile
            // list, exercising the settings hub startup path. The
            // Settings row sits low on the Profile list: scroll up to
            // three times seeking it, and throw if it never appears
            // instead of silently skipping the settings path.
            clickBottomNavTab("Profile") {
                hasTopTitle("Profile") ||
                    waitForAnyText(listOf("Settings", "Sign in to sync your library and follow readers."))
            }
            var settingsClicked = false
            for (scroll in 0..3) {
                val row = findText("Settings")
                if (row != null && clickObject(row)) {
                    settingsClicked = true
                    break
                }
                if (scroll < 3) scrollDown()
            }
            if (!settingsClicked) {
                throw AssertionError("Settings row not found on Profile after scrolling")
            }
            if (!hasTopTitle("Settings") && !waitForAnyText(listOf("English"), 5_000)) {
                throw AssertionError("Settings hub did not open")
            }
            scrollDown()
            scrollUp()
            device.pressBack()
            device.waitForIdle()
            if (!bottomBarVisible()) {
                throw AssertionError("Back from Settings did not restore the bottom bar")
            }

            // End back on Home, the default start destination, with
            // the bottom bar visible.
            clickBottomNavTab("Home") {
                hasTopTitle("Home") ||
                    waitForAnyText(listOf("Search stories", "Top 10 trending", "Continue"))
            }
            if (!bottomBarVisible()) {
                throw AssertionError("Journey ended without the bottom bar visible on Home")
            }
        },
    )
}
