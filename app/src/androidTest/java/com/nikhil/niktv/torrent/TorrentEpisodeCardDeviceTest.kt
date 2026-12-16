package com.nikhil.niktv.torrent

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.discovery.components.ModernEpisodeCard
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.*
import org.junit.Assert.*
import org.junit.Test

class TorrentEpisodeCardDeviceTest {
    @Test fun episodeCardsMatchIptvAndRetainDpadActionsAcrossLayouts() {
        val ins=InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val phone=InstrumentationRegistry.getArguments().getString("phoneOnly")=="true"
        for (scene in if(phone)listOf("phone-list","phone-grid","landscape-list")else listOf("tablet-list","tablet-grid","tv-list")) {
            val host=ins.startActivitySync(Intent(ins.targetContext,PlaybackFixtureHostActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlaybackFixtureHostActivity
            val wide=!scene.startsWith("phone")
            val list=scene.endsWith("list")
            val entry=FocusRequester();val iptvFocus=FocusRequester();val torrentFocus=FocusRequester()
            val card=DiscoveryCard(1668,true,"Friends")
            val episode=TmdbEpisode(5,10,"The One with the Inappropriate Sister","A short episode description.","1998-12-17",null)
            val saved=TorrentLibraryEntry("tmdb-tv:1668",tmdbId=1668,title="Friends",series=true,season=5,episode=10,
                positionMillis=300000,durationMillis=1333000,updatedAt=1)
            val media=card.media.copy(id="fixture:episode",title=episode.name!!,description=episode.overview,
                seasonNumber=5,episodeNumber=10,episodeAirDate=episode.airDate)
            var plays=0;var manual=0
            fun nodes():List<AccessibilityNodeInfo>{
                ins.uiAutomation.clearCache();val all=mutableListOf<AccessibilityNodeInfo>()
                fun visit(n:AccessibilityNodeInfo?){n?:return;all+=n;repeat(n.childCount){visit(n.getChild(it))}}
                visit(ins.uiAutomation.rootInActiveWindow);return all
            }
            fun contains(n:AccessibilityNodeInfo,label:String):Boolean=n.text?.toString()==label||n.contentDescription?.toString()==label||
                (0 until n.childCount).any{n.getChild(it)?.let{contains(it,label)}==true}
            fun await(message:String,check:()->Boolean){val until=SystemClock.uptimeMillis()+8000
                while(SystemClock.uptimeMillis()<until){ins.waitForIdleSync();if(check())return;SystemClock.sleep(50)};assertTrue(message,check())}
            fun bounds(marker:String)=Rect().also{r->nodes().first{it.contentDescription?.toString()==marker}.getBoundsInScreen(r)}
            fun focused(marker:String):Boolean{val area=bounds(marker);return nodes().any{n->n.isFocused&&Rect().also(n::getBoundsInScreen).let(area::contains)}}
            try {
                ins.setInTouchMode(false)
                if(phone){ins.runOnMainSync{host.requestedOrientation=if(wide)ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
                    await("Physical phone orientation settles"){host.resources.configuration.orientation==if(wide)Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT}}
                ins.runOnMainSync{host.setContent{
                    val config=Configuration(LocalConfiguration.current).apply{
                        if(!phone){screenWidthDp=1000;screenHeightDp=680;smallestScreenWidthDp=680}
                        uiMode=if(scene.startsWith("tv"))Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
                    }
                    CompositionLocalProvider(LocalConfiguration provides config){MaterialTheme(colorScheme=NikColors){
                        var actions by remember{mutableStateOf(false)}
                        fun close(){torrentFocus.requestFocus();actions=false}
                        val cell=Modifier.width(if(wide)340.dp else 320.dp).then(if(!list)Modifier.height(if(wide)160.dp else 196.dp)else if(wide)Modifier.height(78.dp)else Modifier)
                        Surface(color=NikColors.background,contentColor=NikColors.onBackground){Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Button({},Modifier.focusRequester(entry)){Text("Episode controls")}
                            Text("IPTV")
                            ModernEpisodeCard(media,card.media,PlaybackProgress(media.id,300000,1333000,1),true,{},null,0,null,null,
                                landscapePoster=!list,wideList=list&&wide,compactList=wide,showAlternateSources=false,
                                modifier=cell.focusRequester(iptvFocus).semantics{contentDescription="IPTV card"})
                            Text("Torrent")
                            TorrentEpisodeCard(card,episode,saved,list,wide,
                                modifier=cell.focusRequester(torrentFocus).semantics{contentDescription="Torrent card"},
                                onClick={plays++},onOptionsRequest={actions=true})
                            if(actions)TorrentEpisodeTileActions(playAlternate={plays++},searchTorrents={},
                                searchAlternate={manual++;close()}, dismiss = ::close)
                        }}
                        LaunchedEffect(Unit){entry.requestFocus()}
                    }}
                }}
                await("Both actual episode cards are mounted"){nodes().any{it.contentDescription?.toString()=="Torrent card"}}
                // Allow the orientation change and system-bar insets to settle before measuring.
                var previousBounds: Rect? = null
                var steady = 0
                await("Both cards have settled at the same size") {
                    val torrent = bounds("Torrent card")
                    val iptv = bounds("IPTV card")
                    steady = if (torrent == previousBounds && torrent.width() == iptv.width() &&
                        torrent.height() == iptv.height()) steady + 1 else 0
                    previousBounds = torrent
                    steady >= 3
                }
                val original=bounds("Torrent card")
                assertEquals("Portal cards have equal width",bounds("IPTV card").width(),original.width())
                assertEquals("Portal cards have equal height",bounds("IPTV card").height(),original.height())
                ins.runOnMainSync{iptvFocus.requestFocus()};await("IPTV card is focusable"){focused("IPTV card")}
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);await("Down reaches Torrent card"){focused("Torrent card")}
                assertEquals("Focus does not resize the episode card",original,bounds("Torrent card"))
                NavigationAuditEvidence.capture("episode-card-match-$scene")
                val down=SystemClock.uptimeMillis();ins.sendKeySync(KeyEvent(down,down,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER,0))
                SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong()+150)
                ins.sendKeySync(KeyEvent(down,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER,0))
                await("Hold opens options on manual source search"){nodes().any{it.isFocused&&contains(it,"Search alternate sources")}}
                assertEquals(0,plays)
                assertEquals("Opening the flat menu does not start a search",0,manual)
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Search action restores the original episode focus"){manual==1&&focused("Torrent card")}
                assertEquals(0,plays)
            }catch(error:Throwable){NavigationAuditEvidence.capture("episode-card-failure-$scene");throw error}
            finally{ins.runOnMainSync{host.finish()};ins.setInTouchMode(true)}
        }
    }
}
