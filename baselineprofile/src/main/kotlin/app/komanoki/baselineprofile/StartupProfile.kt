package app.komanoki.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records the code used by cold start, the tabs and scrolling. */
@RunWith(AndroidJUnit4::class)
class StartupProfile {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = "app.komanoki", includeInStartupProfile = true, maxIterations = 4) {
        pressHome()
        startActivityAndWait()
        // The first start of a fresh install shows the welcome pages.
        device.wait(Until.findObject(By.text("Skip")), 2_000)?.let { it.click(); device.wait(Until.hasObject(By.desc("Library")), 5_000) }
        for (tab in listOf("Library", "Activity", "Browse", "You", "Home")) {
            device.findObject(By.desc(tab))?.click()
            device.waitForIdle()
        }
        // Needs a network for covers; without one the profile still captures the shell.
        device.wait(Until.hasObject(By.scrollable(true)), 5_000)
        // Covers arriving can replace the node between finding and using it.
        for (way in listOf(Direction.DOWN, Direction.UP)) runCatching {
            device.findObject(By.scrollable(true))?.apply { setGestureMargin(device.displayWidth / 5); fling(way) }
        }
        device.waitForIdle()
    }
}
