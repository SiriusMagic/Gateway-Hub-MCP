package com.zirakusa.gatewayhub

import android.content.Intent
import com.zirakusa.gatewayhub.assistant.AssistantActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class LauncherTest {
    @Test fun launcherOpensLuciaWithoutAnOwnerSession() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        Robolectric.buildActivity(MainActivity::class.java, launcher).create().use { controller ->
            val activity = controller.get()
            val started = shadowOf(activity).nextStartedActivity
            assertEquals(AssistantActivity::class.java.name, started?.component?.className)
            assertNull(started?.action)                                           // the icon alone opens the chat, mic off
            assertTrue(activity.isFinishing)
        }
    }

    @Test fun explicitAdministrationStaysOnTheHubSignInScreen() {
        val manageHub = Intent(MainActivity.ACTION_MANAGE_HUB)
        Robolectric.buildActivity(MainActivity::class.java, manageHub).create().use { controller ->
            val activity = controller.get()
            assertNull(shadowOf(activity).nextStartedActivity)
            assertFalse(activity.isFinishing)
        }
    }

    /** One app, one icon: «Arka»; the assistant opens from it, its shortcut and its tile. */
    @Test fun oneIconNamedArka() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        val icons = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0)
        assertEquals(listOf("com.zirakusa.gatewayhub.Home"), icons.map { it.activityInfo.name })                // «Anillos»; «Órbitas» is off
        ArkaIcon.apply(context, ArkaIcon.ORBITS)
        assertEquals(listOf("com.zirakusa.gatewayhub.HomeOrbitas"), pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName), 0).map { it.activityInfo.name })
        ArkaIcon.apply(context, ArkaIcon.RINGS)
        assertEquals("Arka", context.getString(R.string.app_name))
    }

    /** Arka does not offer itself for the power button: no assistant intents, no voice-interaction service. */
    @Test fun arkaIsNotAPhoneAssistant() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        for (action in listOf(Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND, "android.intent.action.VOICE_ASSIST", "android.speech.action.VOICE_SEARCH_HANDS_FREE"))
            assertEquals(action, emptyList<String>(), pm.queryIntentActivities(Intent(action).setPackage(context.packageName), 0).map { it.activityInfo.name })
        assertEquals(0, pm.queryIntentServices(Intent("android.service.voice.VoiceInteractionService").setPackage(context.packageName), 0).size)
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        for (word in listOf("intent.action.ASSIST", "VOICE_COMMAND", "BIND_VOICE_INTERACTION", "voice_interaction"))
            assertFalse(word, word in manifest)
        // The recognizer for other apps stays.
        assertEquals(1, pm.queryIntentServices(Intent("android.speech.RecognitionService").setPackage(context.packageName), 0).size)
    }

    /** The icon's shortcuts: «Abrir asistente» (no fixed name) and «Administrar el hub», both through ShortcutActivity. */
    @Test fun shortcutsSayAbrirAsistenteAndGoThroughTheTrampoline() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val parser = context.resources.getXml(R.xml.shortcuts)
        val android = "http://schemas.android.com/apk/res/android"
        data class Shortcut(val id: String, val short: String, val long: String, var action: String? = null, var target: String? = null)
        val found = mutableListOf<Shortcut>()
        while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) continue
            when (parser.name) {
                "shortcut" -> found += Shortcut(parser.getAttributeValue(android, "shortcutId"),
                    context.getString(parser.getAttributeResourceValue(android, "shortcutShortLabel", 0)),
                    context.getString(parser.getAttributeResourceValue(android, "shortcutLongLabel", 0)))
                "intent" -> found.last().apply {
                    action = parser.getAttributeValue(android, "action"); target = parser.getAttributeValue(android, "targetClass")
                }
            }
        }
        assertEquals(listOf(
            Shortcut("lucia", "Asistente", "Abrir asistente", ArkaLaunch.OPEN_ASSISTANT, ShortcutActivity::class.java.name),
            Shortcut("hub", "Hub", "Administrar el hub", MainActivity.ACTION_MANAGE_HUB, ShortcutActivity::class.java.name),
        ), found)
        assertTrue(found.none { "Lucía" in it.short || "Lucía" in it.long })
    }

    @Test fun shortcutsReuseArkasRunningTask() {
        fun started(action: String?) = Robolectric.buildActivity(ShortcutActivity::class.java, Intent(action)).create().use { c ->
            assertTrue(c.get().isFinishing)                                       // no window of its own
            shadowOf(c.get()).nextStartedActivity
        }
        val assistant = requireNotNull(started(ArkaLaunch.OPEN_ASSISTANT))
        assertEquals(AssistantActivity::class.java.name, assistant.component?.className)
        assertEquals(AssistantActivity.LISTEN, assistant.action)                 // «Abrir asistente»: the microphone turns on
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, assistant.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        assertEquals(0, assistant.flags and (Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT))
        val hub = requireNotNull(started(MainActivity.ACTION_MANAGE_HUB))
        assertEquals(MainActivity::class.java.name, hub.component?.className)
        assertEquals(MainActivity.ACTION_MANAGE_HUB, hub.action)
        assertEquals(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT, hub.flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        assertEquals(0, hub.flags and (Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT))
        assertNull(started("com.example.OTRA"))                                    // anything else: nothing
        // One task: the assistant (one instance) shares the icon's affinity; the trampoline stays out of Recents.
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        fun info(c: Class<*>) = pm.getActivityInfo(android.content.ComponentName(context, c), 0)
        assertEquals(android.content.pm.ActivityInfo.LAUNCH_SINGLE_TASK, info(AssistantActivity::class.java).launchMode)
        assertEquals(info(MainActivity::class.java).taskAffinity, info(AssistantActivity::class.java).taskAffinity)
        val trampoline = info(ShortcutActivity::class.java)
        assertTrue(trampoline.taskAffinity.isNullOrEmpty())
        assertTrue(trampoline.flags and android.content.pm.ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertTrue(trampoline.flags and android.content.pm.ActivityInfo.FLAG_NO_HISTORY != 0)
    }
}
