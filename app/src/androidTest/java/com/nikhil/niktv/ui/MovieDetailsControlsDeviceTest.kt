package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

class MovieDetailsControlsDeviceTest {
    @Test fun movieTrailerIsInMoreAndDetailsHaveNoProfileControlAcrossLayouts() {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        ins.setInTouchMode(false)
        fun nodes(): List<AccessibilityNodeInfo> {
            ins.uiAutomation.clearCache()
            val result=mutableListOf<AccessibilityNodeInfo>()
            fun visit(n: AccessibilityNodeInfo?) { n ?: return; result+=n; repeat(n.childCount) { visit(n.getChild(it)) } }
            visit(ins.uiAutomation.rootInActiveWindow); return result
        }
        fun find(label:String) = nodes().firstOrNull { it.text?.toString()==label || it.contentDescription?.toString()==label }
        fun focused(label:String) = generateSequence(find(label)) { it.parent }.any { it.isFocused }
        fun await(label:String, condition:()->Boolean) {
            val end=SystemClock.uptimeMillis()+6000
            while(SystemClock.uptimeMillis()<end) { ins.waitForIdleSync(); if(condition())return; SystemClock.sleep(50) }
            assertTrue(label,condition())
        }
        val card=DiscoveryCard(1,false,"Movie details fixture",overview="A description of the selected movie.",date="2020-01-01")
        val source=object:DiscoveryDataSource {
            override suspend fun providerDetails(item:MediaItem,type:CatalogType,stale:(DiscoveryDetails)->Unit)=DiscoveryDetails(card)
            override suspend fun feed(section:TmdbHomeSection,stale:(List<DiscoveryCard>)->Unit)=emptyList<DiscoveryCard>()
            override suspend fun details(card:DiscoveryCard,stale:(DiscoveryDetails)->Unit)=DiscoveryDetails(card)
            override suspend fun related(card:DiscoveryCard)=emptyList<DiscoveryCard>()
            override suspend fun collection(id:Int)=emptyList<DiscoveryCard>()
            override suspend fun reviews(card:DiscoveryCard)=emptyList<DiscoveryReview>()
            override suspend fun episodes(card:DiscoveryCard,season:Int)=emptyList<DiscoveryEpisode>()
        }
        try { for(layout in listOf("phone","tablet","tv")) {
            val host=ins.startActivitySync(Intent(ins.targetContext,PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            try {
                ins.runOnMainSync { host.setContent {
                    val config=Configuration(LocalConfiguration.current).apply {
                        screenWidthDp=if(layout=="phone")390 else 1000
                        screenHeightDp=if(layout=="phone")800 else 680
                        smallestScreenWidthDp=if(layout=="phone")390 else 680
                        uiMode=if(layout=="tv")Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                    }
                    CompositionLocalProvider(LocalConfiguration provides config) { MaterialTheme(colorScheme=NikColors) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            ProviderDetailHeader(card.media,CatalogType.MOVIES,null,{}, {}, {},false, {}, {},
                                remember { FocusRequester() }, metadataSource=source,initialCard=card,showMovieOptions=false)
                        }
                    } }
                } }
                await("Details show More") { find("More")!=null }
                fun buttonBounds(label:String):android.graphics.Rect {
                    var node=requireNotNull(find(label)); while(!node.isFocusable && node.parent!=null)node=node.parent
                    return android.graphics.Rect().also { node.getBoundsInScreen(it) }
                }
                val playBounds=buttonBounds("Play")
                val moreBounds=buttonBounds("More")
                assertTrue("More shares Play's action row",kotlin.math.abs(playBounds.centerY()-moreBounds.centerY())<=1)
                assertTrue("My List shares the same action row",kotlin.math.abs(playBounds.centerY()-buttonBounds("My List").centerY())<=1)
                assertNull("Trailer is removed from hero",find("Watch trailer"))
                assertFalse("Movie header has no profile icon",nodes().any { it.contentDescription?.toString()?.startsWith("Switch profile:")==true })
                var action=requireNotNull(find("Play")); while(!action.isFocusable && action.parent!=null)action=action.parent
                assertTrue(action.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Right reaches My List in the action row") { focused("My List") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Right reaches More in the same row") { focused("More") }
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Trailer is available in More") { find("Watch trailer")!=null }
                navigateSheetDpadTo("Watch trailer")
                NavigationAuditEvidence.capture("movie-details-more-$layout")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("More regains focus after closing") { find("Watch trailer")==null && focused("More") }
            } finally { ins.runOnMainSync { host.finish() } }
        } } finally { ins.setInTouchMode(true) }
    }
}
