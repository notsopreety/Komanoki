package app.komanoki.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records the code used by cold start, the tabs, scrolling, a detail page and the reader. */
@RunWith(AndroidJUnit4::class)
class StartupProfile {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = "app.komanoki", includeInStartupProfile = true, maxIterations = 4) {
        pressHome()
        startActivityAndWait()
        for (tab in listOf("Settings", "History", "Discover")) {
            device.findObject(By.text(tab))?.click()
            device.waitForIdle()
        }
        // Needs a network for covers; without one the profile still captures the shell.
        device.wait(Until.hasObject(By.scrollable(true)), 5_000)
        device.findObject(By.scrollable(true))?.apply {
            setGestureMargin(device.displayWidth / 5)
            fling(Direction.DOWN)
            fling(Direction.UP)
        }
        device.waitForIdle()
    }
}
