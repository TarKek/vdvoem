package app.vdvoem.ci

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Checks the shipped Activity through accessibility, including Compose's native semantics. */
@RunWith(AndroidJUnit4::class)
class AppSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext

    @Test
    fun homePairKeyboardThemesAndLargeText() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
        }
        device.executeShellCommand("cmd uimode night no")
        launch()
        assertHome()
        screenshot("01-home-light")

        val pairButton = device.wait(
            Until.findObject(By.desc(Pattern.compile("Пара: изменить|Couple: edit"))),
            TIMEOUT
        )
        assertNotNull("The pair editor must be accessible from Home", pairButton)
        pairButton!!.click()
        assertTrue("Pair editor has two editable names", device.wait(
            Until.hasObject(By.clazz("android.widget.EditText")), TIMEOUT
        ))
        val fields = device.findObjects(By.clazz("android.widget.EditText"))
        assertTrue("Expected both name fields", fields.size >= 2)
        assertFormattedResources()
        fields[0].click()
        fields[0].setText("CI Anna")
        fields[1].click()
        fields[1].setText("CI Victor")
        val inputMethod = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            .substringBefore('/')
        assertTrue("Software keyboard must open", device.wait(Until.hasObject(By.pkg(inputMethod)), TIMEOUT))
        screenshot("02-pair-keyboard")
        device.pressBack()
        val saveButton = device.wait(Until.findObject(By.text(Pattern.compile("Сохранить|Save"))), TIMEOUT)
        assertNotNull("Pair Save button", saveButton)
        saveButton!!.click()
        assertHome()
        assertTrue(device.wait(Until.hasObject(By.text(Pattern.compile(".*CI Anna.*"))), TIMEOUT))
        assertTrue(device.wait(Until.hasObject(By.text(Pattern.compile(".*CI Victor.*"))), TIMEOUT))

        device.executeShellCommand("cmd uimode night yes")
        assertHome()
        screenshot("03-home-dark")
        device.executeShellCommand("settings put system font_scale 1.5")
        assertHome()
        screenshot("04-home-dark-large-text")
        device.setOrientationLeft()
        assertHome()
        screenshot("05-home-dark-large-text-landscape")
        device.setOrientationNatural()
        device.unfreezeRotation()
        device.executeShellCommand("settings put system font_scale 1.0")
    }

    private fun launch() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("App launch intent", intent)
        context.startActivity(intent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    private fun assertHome() {
        assertTrue("Home is visible", device.wait(Until.hasObject(
            By.text(Pattern.compile("Главная|Home"))
        ), TIMEOUT))
        device.waitForIdle()
        assertFormattedResources()
    }

    private fun assertFormattedResources() {
        assertFalse("Shared resources must format counts and decode apostrophes", device.hasObject(
            By.text(Pattern.compile(".*%(?:[0-9]+\\$)?[ds].*|.*\\\\['\"].*"))
        ))
    }

    private fun screenshot(name: String) {
        val output = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        val directory = (output?.let(::File) ?: File(context.getExternalFilesDir(null), "ci"))
            .apply { mkdirs() }
        assertTrue("Screenshot $name", device.takeScreenshot(File(directory, "$name.png")))
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
