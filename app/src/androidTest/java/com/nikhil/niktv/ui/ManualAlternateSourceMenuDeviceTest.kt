package com.nikhil.niktv.ui

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.AlternateStream
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class ManualAlternateSourceMenuDeviceTest {
    @Test fun sharedTileMenuOpensSearchOnlySheetAndRequiresAnExplicitPlay() {
        val ins=InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        val host=ins.startActivitySync(Intent(ins.targetContext,PlaybackFixtureHostActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
        var automaticCalls=0
        var searches=0
        var committed=0
        fun nodes():List<AccessibilityNodeInfo> {
            if (android.os.Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            val all=mutableListOf<AccessibilityNodeInfo>()
            fun visit(n:AccessibilityNodeInfo?){n?:return;all+=n;repeat(n.childCount){visit(n.getChild(it))}}
            visit(ins.uiAutomation.rootInActiveWindow)
            return all
        }
        fun contains(n:AccessibilityNodeInfo,label:String):Boolean = n.text?.toString()==label || n.contentDescription?.toString()==label ||
            (0 until n.childCount).any{n.getChild(it)?.let{child->contains(child,label)}==true}
        fun focused(label:String)=nodes().any{it.isFocused&&contains(it,label)}
        fun await(message:String,check:()->Boolean){
            val until=SystemClock.uptimeMillis()+8000
            while(SystemClock.uptimeMillis()<until){ins.waitForIdleSync();if(check())return;SystemClock.sleep(50)}
            assertTrue(message,check())
        }
        try {
            ins.runOnMainSync{host.setContent{MaterialTheme(colorScheme=NikColors){
                val origin=remember{FocusRequester()}
                var menu by remember{mutableStateOf(false)}
                var picker by remember{mutableStateOf<AlternateSourcePickerState?>(null)}
                val item=MediaItem("fixture:movie","Fixture movie",null,null)
                CompositionLocalProvider(LocalPlayAlternateSource provides { automaticCalls++ },
                    LocalSearchAlternateSource provides {request->
                        searches++
                        picker=AlternateSourcePickerState(request,alternateTargetFor(request),"fixture",searchOnly=true,
                            streams=listOf(AlternateStream("ready","1080p · Fixture","http://127.0.0.1/video.mp4",height=1080)))
                    }) {
                    Column {
                        Button({menu=true},Modifier.focusRequester(origin)){Text("Movie tile")}
                        TileActionsDropdown(menu,{origin.requestFocus();menu=false}){
                            AlternateSourceMenuItem(item,CatalogType.MOVIES,{origin.requestFocus();menu=false},includeReset=false)
                        }
                        picker?.let{state->AlternateSourceDialog(state,{picker=null},{},{committed++;picker=null})}
                    }
                    LaunchedEffect(Unit){origin.requestFocus()}
                }
            }}}
            await("Origin tile receives focus"){focused("Movie tile")}
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Shared menu receives remote focus") { focused("Close tile options") || focused("Play from another source") || focused("Search alternate sources") }
            fun action(label:String):AccessibilityNodeInfo {
                var node=nodes().first{it.text?.toString()==label}
                while(!node.isClickable)node=checkNotNull(node.parent)
                return node
            }
            assertTrue(action("Play from another source").performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Existing Play action is focusable"){focused("Play from another source")}
            val playBounds=android.graphics.Rect().also{action("Play from another source").getBoundsInScreen(it)}
            val searchBounds=android.graphics.Rect().also{action("Search alternate sources").getBoundsInScreen(it)}
            ins.sendKeyDownUpSync(if(searchBounds.centerY()>playBounds.bottom) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Manual search is a distinct next action"){focused("Search alternate sources")}
            assertEquals(0,searches);assertEquals(0,automaticCalls)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Manual chooser opens with a ready result"){nodes().any{it.text?.toString()=="Playback sources"}}
            assertEquals(1,searches);assertEquals(0,automaticCalls);assertEquals(0,committed)
            assertFalse(nodes().any{contains(it,"Pause autoplay")})
            NavigationAuditEvidence.capture("manual-alternate-source-search")
            var play=nodes().first{it.text?.toString()=="Play"}
            while(!play.isClickable)play=checkNotNull(play.parent)
            assertTrue(play.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            await("Explicit Play is reachable"){focused("Play")}
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Only explicit Play starts the chosen result"){committed==1}
            assertEquals(0,automaticCalls)
        } catch(error:Throwable) { NavigationAuditEvidence.capture("manual-alternate-source-failure");throw error
        } finally {ins.runOnMainSync{host.finish()};ins.setInTouchMode(true)}
    }
}
